package github

import errors.{AppError, traverse}

object Usecase {
  def getRepos: Either[AppError, (List[Models.Repo], List[String])] = {
    val userName = config.Config.instance.githubUsername
    val ownerFilter = config.Config.instance.ownerFilter

    for {
      // /user/teams はトークン所有者(認証ユーザー)基準で返るため、通知対象である
      // GITHUB_USERNAME と認証ユーザーが一致していることを先に検証する。
      // 不一致のまま進むと別ユーザー基準のチーム/リポジトリで通知してしまうため、
      // 黙って誤通知せず AppError で明示的に失敗させる。
      authUser <- AuthenticatedUserRepository.find
      _ <- Either.cond(
        authUser.login == userName,
        (),
        AppError(
          s"GITHUB_USERNAME(${userName}) does not match the authenticated user(${authUser.login}); " +
            "/user/teams is scoped to the token owner"
        )
      )

      // 本人が所有するリポジトリを private も含めて取得する。
      // 認証ユーザー基準のエンドポイントだが、上の検証で認証ユーザーと
      // GITHUB_USERNAME の一致を確かめているため、対象は本人のリポジトリになる。
      userRepos <- RepoRepository.findByAuthenticatedUser

      // 本人が直接所属するチーム一覧(org 情報込み)を1リクエストで取得する。
      // GET /user/teams を使うことで org -> teams -> members の N+1 を排除する。
      directTeams <- TeamRepository.findByAuthenticatedUser

      // 直接所属チームに加えて親チームも判定対象に含める。
      // GitHub では親チームの member 一覧に子チームのメンバーも含まれ、
      // 親チーム宛のレビュー依頼やメンションは子チームのメンバーにも届く。
      // /user/teams は直接所属チームのみ返すため、親を辿って補完する。
      // (org 情報を持つチームのみ対象。失敗時は以降を呼ばず短絡する)
      expandedNested <- traverse(
        directTeams.flatMap(team =>
          team.organization.toList.map(org => (org, team))
        )
      ) { case (org, team) =>
        teamWithAncestors(org, team).map(_.map(t => (org, t)))
      }
      // 複数のチームが同じ親を持つ場合があるため、org/slug をキーに一意化する。
      expanded = expandedNested.flatten
        .distinctBy { case (org, team) => (org.login, team.slug) }

      // 対象外の owner(INCLUDE_OWNERS / EXCLUDE_OWNERS)に属するチームは、
      // リポジトリ一覧を取得する前に外す。チームのリポジトリは同じ org が所有する
      // ため、ここで外しても通知結果は変わらず、API の呼び出しだけが減る。
      targetTeams = expanded.filter { case (org, _) =>
        ownerFilter.allows(org.login)
      }

      // 本人が所属するチームがアクセスできるリポジトリを取得する。
      // (org/team を順に取得し、失敗時は以降を呼ばず短絡する)
      teamReposNested <- traverse(targetTeams) { case (org, team) =>
        RepoRepository.findByTeam(org.login, team.slug)
      }
    } yield {
      val teamRepos = teamReposNested.flatten
      // 本人が所属する(親も含む)チームの slug 一覧。チーム宛レビュー依頼の判定に使う。
      val teamSlugs = targetTeams.map { case (_, team) => team.slug }.distinct
      // userRepos と teamRepos の間、または複数チームの間で同一リポジトリが重複しうるため、
      // full_name をキーに一意化する。これにより PullRepository.findByFullName の
      // 無駄な呼び出しと、通知での PR 重複表示を防ぐ。
      // owner での絞り込みはここでリポジトリ単位に適用する。PR の一覧を取得する
      // 前に落とすので、対象外の owner には PR 取得の API も呼ばない。
      val repos = filterByOwner(
        (userRepos ++ teamRepos).distinctBy(_.full_name),
        ownerFilter
      )
      (repos, teamSlugs)
    }
  }

  // owner が絞り込み条件を満たすリポジトリだけを残す純粋関数。
  // owner が不明(None)のリポジトリは、後段の PR 取得でも対象にできないため落とす。
  private[github] def filterByOwner(
      repos: List[Models.Repo],
      filter: config.OwnerFilter
  ): List[Models.Repo] =
    repos.filter(_.owner.exists(owner => filter.allows(owner.login)))

  // 指定チームから親チームを根まで辿り、自身と全祖先チームを返す。
  // /user/teams が返す parent は1階層分しか展開されないため、さらに上の親は
  // TeamRepository.findBySlug で取得する。API を呼ぶ回数はネストの深さに
  // 比例するだけで、チーム数 × メンバー数の N+1 には戻らない。
  private def teamWithAncestors(
      org: Models.Organization,
      team: Models.Team
  ): Either[AppError, List[Models.Team]] = {
    def loop(
        current: Models.Team,
        acc: List[Models.Team]
    ): Either[AppError, List[Models.Team]] =
      current.parent match {
        case None => Right(current :: acc)
        case Some(parent) =>
          TeamRepository
            .findBySlug(org.login, parent.slug)
            .flatMap(full => loop(full, current :: acc))
      }
    loop(team, Nil)
  }

  def getAssignPulls: Either[
    AppError,
    (List[Models.Pull], List[Models.Pull], List[Models.Pull])
  ] = {
    val userName = config.Config.instance.githubUsername

    for {
      reposAndSlugs <- getRepos
      (repos, teamSlugs) = reposAndSlugs

      // 対象リポジトリすべての open PR を集約する。
      // repo.owner は Option のため owner 不明のリポジトリは対象から除外し、
      // (owner, repo) を順に取得して失敗時は以降を呼ばず短絡する。
      pullsNested <- traverse(
        repos.flatMap(repo => repo.owner.toList.map(owner => (owner, repo)))
      ) { case (owner, repo) =>
        PullRepository.findByFullName(owner.login, repo.name)
      }
    } yield {
      // draft の PR はまだレビューを依頼する段階にないため、通知対象から除外する。
      // 除外ラベル(EXCLUDE_LABELS)の付いた PR も同じ位置で落とす。自動マージされる
      // PR のように、人のレビューを待っていないものを通知に載せないためである。
      // 区分に振り分ける前に落とすので、3区分のすべてに除外が適用される。
      val excludeLabels = config.Config.instance.excludeLabels
      val allPulls = pullsNested.flatten
        .filterNot(_.draft)
        .filterNot(_.hasAnyLabel(excludeLabels))

      // 本人が assignee に指定されている PR。
      val assignPulls = allPulls.filter(_.assignees.exists(_.login == userName))
      // 本人が個人としてレビュアー指名されている PR。
      val reviewerPulls =
        allPulls.filter(_.requested_reviewers.exists(_.login == userName))
      // 本人の所属チームがレビュアー指名されている PR。
      val teamReviewerPulls =
        allPulls.filter(
          _.requested_teams.exists(team => teamSlugs.contains(team.slug))
        )

      (assignPulls, reviewerPulls, teamReviewerPulls)
    }
  }
}
