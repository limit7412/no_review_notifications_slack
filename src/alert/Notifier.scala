package alert

import scala.util.control.NonFatal
import sttp.client4.quick._
import upickle.default._

// 実行時エラーを ALERT_WEBHOOK_URL へ通知する。
// Lambda ランタイムの catch から呼ばれ、失敗が CloudWatch Logs にしか残らず
// 誰にも気づかれない状態を防ぐ。
object Notifier {
  // 通知本文に載せるエラーメッセージの上限(文字数)。
  // 外部 API のエラー応答(HTML など)がそのままメッセージに入ることがあり、
  // Slack / Discord の本文長の上限を超えないように切り詰める。
  private[alert] val MaxMessageLength = 1500

  private val Title = "no_review_notifications_slack でエラーが発生しました"

  // エラーをアラート用 webhook へ送る。
  // ALERT_WEBHOOK_URL が未設定なら何もしない。送信の失敗は握りつぶしてログへ出すだけにし、
  // 呼び出し元(Lambda へのエラー応答)を妨げない。
  def send(e: Throwable): Unit =
    config.Config.instance.alertWebhookUrl.foreach { url =>
      try {
        val res = basicRequest
          .post(uri"$url")
          .header("Content-Type", "application/json")
          .body(payload(config.Config.instance.notifyMode, e))
          .send()
        res.body.left.foreach { body =>
          System.err.println(s"failed to send alert: ${res.code} ${body}")
        }
      } catch {
        case NonFatal(sendError) =>
          System.err.println(s"failed to send alert: ${sendError}")
      }
    }

  // 通知先モードに応じた webhook のペイロード(JSON)を組み立てる。
  // アラート用 webhook は、通常の通知と同じ媒体(NOTIFY_MODE)を前提とする。
  private[alert] def payload(notifyMode: String, e: Throwable): String = {
    val text = describe(e)
    val color = _root_.notify.Color.Crimson
    notifyMode match {
      case "discord" =>
        write(
          discord.Models.Post(embeds =
            List(
              discord.Models.Embed(
                title = Title,
                description = text,
                color = Integer.parseInt(color.hex.stripPrefix("#"), 16)
              )
            )
          )
        )
      case _ =>
        write(
          slack.Models.Post(
            List(
              slack.Models.Attachment(
                fallback = Title,
                color = color.hex,
                title = Title,
                text = text
              )
            )
          )
        )
    }
  }

  // 例外を通知本文にする。メッセージが無い例外はクラス名で代用する。
  private[alert] def describe(e: Throwable): String = {
    val message = Option(e.getMessage).getOrElse(e.getClass.getName)
    if (message.length <= MaxMessageLength) message
    else message.take(MaxMessageLength) + "...(省略)"
  }
}
