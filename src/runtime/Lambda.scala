package serverless

import sttp.client4.quick._
import upickle.default._
import scala.annotation.tailrec
import scala.util.control.NonFatal

object Lambda {
  case class CloudWatchScheduledEventRequest(
      time: String
  ) derives ReadWriter

  case class Response(statusCode: Int = 0, body: String) derives ReadWriter
  case class ErrorResponse(statusCode: Int = 0, body: ErrorMessage)
      derives ReadWriter
  case class ErrorMessage(msg: String, error: String) derives ReadWriter

  // onError は callback が例外を送出したときに呼ばれる(エラー通知などに使う)。
  def Handler[A: Reader](
      name: String,
      callback: A => Response,
      onError: Exception => Unit = _ => ()
  ): Lambda.type = {
    if (name == sys.env("_HANDLER")) {
      handler(callback, onError)
    }

    this
  }
  // Lambda カスタムランタイムのイベントループ。
  // /next で次の呼び出しを取得し、callback を実行し、結果を /response か /error へ通知する。
  // この繰り返しを末尾再帰(@tailrec)で行い、長時間稼働(ウォーム)でもスタックが伸びないことを保証する。
  @tailrec
  private def handler[A: Reader](
      callback: A => Response,
      onError: Exception => Unit
  ): Nothing = {
    val response = quickRequest
      .get(
        uri"http://${sys.env("AWS_LAMBDA_RUNTIME_API")}/2018-06-01/runtime/invocation/next"
      )
      .send()
    val requestID = response.header("Lambda-Runtime-Aws-Request-Id")

    try {
      val decodeBody = read[A](response.body)
      val result = callback(decodeBody)

      basicRequest
        .post(
          uri"http://${sys.env("AWS_LAMBDA_RUNTIME_API")}/2018-06-01/runtime/invocation/$requestID/response"
        )
        .body(write(result))
        .send()
    } catch {
      case e: Exception => {
        e.printStackTrace()
        // onError 自体の失敗で /error への応答が欠けないよう、ここで握りつぶす。
        try onError(e)
        catch { case NonFatal(hookError) => hookError.printStackTrace() }
        basicRequest
          .post(
            uri"http://${sys.env("AWS_LAMBDA_RUNTIME_API")}/2018-06-01/runtime/invocation/$requestID/error"
          )
          .body(
            write(
              ErrorResponse(
                statusCode = 500,
                body = ErrorMessage("Internal Lambda Error", errors.describe(e))
              )
            )
          )
          .send()
      }
    }

    handler[A](callback, onError)
  }
}
