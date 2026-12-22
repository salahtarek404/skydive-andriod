package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Wire
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import org.slf4j.LoggerFactory
import java.security.MessageDigest

private const val MAX_BODY = 512 * 1024L
private const val MAX_TASK = 4000
private val log = LoggerFactory.getLogger("skydive")

/** The server's few routes. Every one needs the pairing [code]. Nothing logs a task or a screen. */
fun Application.skydive(
    sessions: Sessions,
    code: String,
) {
    install(ContentNegotiation) { json() }
    install(
        createApplicationPlugin("Pairing") {
            onCall { call ->
                val sent =
                    call.request.headers[HttpHeaders.Authorization]
                        .orEmpty()
                        .removePrefix("Bearer ")
                val length = call.request.contentLength()
                when {
                    !same(
                        sent,
                        code,
                    ) -> call.problem(HttpStatusCode.Unauthorized, "This phone isn't paired with the server.")
                    // A body without a length can't be checked before it is read.
                    length == null && call.request.headers[HttpHeaders.TransferEncoding] != null ->
                        call.problem(HttpStatusCode.LengthRequired, "The request has no length.")
                    (length ?: 0) > MAX_BODY -> call.problem(HttpStatusCode.PayloadTooLarge, "The screen is too large.")
                }
            }
        },
    )
    routing {
        get("/v1/health") { call.respond(HttpStatusCode.NoContent) }
        post("/v1/sessions") {
            call.answering {
                val task = call.receive<Wire.Start>().task.trim()
                if (task.isEmpty() || task.length > MAX_TASK) {
                    call.problem(HttpStatusCode.BadRequest, "The task is empty or too long.")
                } else {
                    call.respond(Wire.Started(sessions.start(task)))
                }
            }
        }
        post("/v1/sessions/{id}/step") {
            call.answering {
                val reply = sessions.step(call.parameters["id"].orEmpty(), call.receive<Observation>())
                if (reply == null) {
                    call.problem(HttpStatusCode.NotFound, "That task has ended.")
                } else {
                    call.respond(reply)
                }
            }
        }
        delete("/v1/sessions/{id}") {
            sessions.end(call.parameters["id"].orEmpty())
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private suspend fun ApplicationCall.answering(work: suspend () -> Unit) =
    try {
        work()
    } catch (error: ModelException) {
        log.warn("AI problem: {} ({})", error.message, error.cause?.javaClass?.simpleName ?: "limit")
        problem(HttpStatusCode.BadGateway, error.message)
    }

private suspend fun ApplicationCall.problem(
    status: HttpStatusCode,
    text: String,
) = respond(status, Wire.Problem(text))

/** Compares in constant time, so the code can't be guessed letter by letter. */
private fun same(
    a: String,
    b: String,
) = MessageDigest.isEqual(a.encodeToByteArray(), b.encodeToByteArray())
