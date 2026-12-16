package github

import sttp.client4.quick._
import upickle.default._
import sttp.model.Method
import sttp.model.Uri
import scala.util.{Try, Success, Failure}
import errors.AppError

val GITHUB_API_URL = "https://api.github.com"

private def githubRequest(method: Method, path: Uri) = {
  basicRequest
    .method(method, path)
    .header("Authorization", s"token ${config.Config.instance.githubToken}")
}

// GitHub API から List[T] を取得する共通処理。
// HTTP エラーもパース失敗も AppError の Left として返し、
// 呼び出し側(Usecase 層)で集約して判断できるようにする。
private def getList[T: Reader](
    path: Uri,
    label: => String
): Either[AppError, List[T]] =
  githubRequest(Method.GET, path).send().body match {
    case Right(res) =>
      Try(read[List[T]](res)) match {
        case Success(list) => Right(list)
        case Failure(e) => Left(AppError(s"failed to parse ${label}", Some(e)))
      }
    case Left(e) =>
      Left(AppError(s"${label} not found: ${e}"))
  }

// GitHub API から単一オブジェクト T を取得する共通処理。getList の単体版。
private def getOne[T: Reader](
    path: Uri,
    label: => String
): Either[AppError, T] =
  githubRequest(Method.GET, path).send().body match {
    case Right(res) =>
      Try(read[T](res)) match {
        case Success(value) => Right(value)
        case Failure(e) => Left(AppError(s"failed to parse ${label}", Some(e)))
      }
    case Left(e) =>
      Left(AppError(s"${label} not found: ${e}"))
  }

// 1ページあたりの取得件数。GitHub API の per_page の上限値。
private val PER_PAGE = 100

// GitHub API のページネーションを最後まで辿り、List[T] を全件取得する。
// per_page には GitHub の上限である 100 を指定し、取得件数が per_page 未満に
// なったページを最終ページとみなして打ち切る。エラー時はそこで短絡する。
private def getListAll[T: Reader](
    path: Uri,
    label: => String
): Either[AppError, List[T]] = {
  def loop(page: Int, acc: List[T]): Either[AppError, List[T]] =
    getList[T](
      path.addParam("per_page", PER_PAGE.toString).addParam("page", page.toString),
      label
    ) match {
      case Left(e) => Left(e)
      case Right(list) =>
        val merged = acc ++ list
        if (list.size < PER_PAGE) Right(merged) else loop(page + 1, merged)
    }
  loop(1, Nil)
}

object RepoRepository {
  // 認証ユーザーが所有するリポジトリを private も含めて取得する。
  // GET /users/{username}/repos は認証していても public リポジトリしか返さず、
  // private リポジトリの PR が通知から漏れていた (#69)。認証ユーザー基準の
  // GET /user/repos に affiliation=owner を付け、所有するものだけに絞る。
  // affiliation の既定値は collaborator と organization_member も含むため、
  // 指定を外すと所有していないリポジトリまで対象が広がる。
  // private リポジトリを返すには、トークン(classic)に repo スコープが要る。
  def findByAuthenticatedUser: Either[AppError, List[Models.Repo]] =
    getListAll[Models.Repo](
      uri"${GITHUB_API_URL}/user/repos?affiliation=owner",
      "authenticated user repos data"
    )

  def findByTeam(
      login: String,
      slug: String
  ): Either[AppError, List[Models.Repo]] =
    getListAll[Models.Repo](
      uri"${GITHUB_API_URL}/orgs/${login}/teams/${slug}/repos",
      s"team(${login}, ${slug}) repos data"
    )
}

object AuthenticatedUserRepository {
  // GITHUB_TOKEN が指す認証ユーザー本人を取得する。
  // /user/teams など認証ユーザー基準のエンドポイントを使う前に、
  // 認証ユーザーが GITHUB_USERNAME と一致しているかを検証するために用いる。
  def find: Either[AppError, Models.User] =
    getOne[Models.User](
      uri"${GITHUB_API_URL}/user",
      "authenticated user data"
    )
}

object TeamRepository {
  // 認証ユーザーが所属するチーム一覧を取得する。
  // 各チームには所属 org 情報(organization)が含まれるため、
  // org -> teams -> members の多段呼び出し(N+1)を排除できる。
  // /user/teams はページネーション対象のため全ページを辿って取得する。
  def findByAuthenticatedUser: Either[AppError, List[Models.Team]] =
    getListAll[Models.Team](
      uri"${GITHUB_API_URL}/user/teams",
      "authenticated user teams data"
    )

  // 単一チームの完全な情報を取得する。/user/teams が返す parent は1階層分しか
  // 展開されないため、親チームをさらに上へ辿る際に使う。
  def findBySlug(
      login: String,
      slug: String
  ): Either[AppError, Models.Team] =
    getOne[Models.Team](
      uri"${GITHUB_API_URL}/orgs/${login}/teams/${slug}",
      s"team(${login}, ${slug}) data"
    )
}

object PullRepository {
  def findByFullName(
      owner: String,
      name: String
  ): Either[AppError, List[Models.Pull]] =
    getListAll[Models.Pull](
      uri"${GITHUB_API_URL}/repos/${owner}/${name}/pulls",
      s"target(${owner}, ${name}) pulls data"
    )
}
