package com.vishnurajeevan.libroabs.server

import com.vishnurajeevan.libroabs.models.server.ApplicationLogLevel
import com.vishnurajeevan.libroabs.models.server.ServerInfo
import com.vishnurajeevan.libroabs.server.api.IsbnsRequest
import com.vishnurajeevan.libroabs.server.api.LibraryService
import com.vishnurajeevan.libroabs.server.api.MarkExistingRequest
import com.vishnurajeevan.libroabs.server.api.QueuedResponse
import com.vishnurajeevan.libroabs.server.route.DownloadHistory
import com.vishnurajeevan.libroabs.server.route.Info
import com.vishnurajeevan.libroabs.server.route.RouteHandler
import com.vishnurajeevan.libroabs.server.route.Update
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.resources.Resources
import io.ktor.server.resources.delete
import io.ktor.server.resources.get
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import org.slf4j.event.Level
import kotlin.reflect.KClass

private val indexHtml: String? by lazy {
  LibraryService::class.java.classLoader
    .getResourceAsStream("static/index.html")
    ?.bufferedReader()
    ?.use { it.readText() }
}

@Suppress("UNCHECKED_CAST")
fun setupServer(
  onUpdate: suspend (overwrite: Boolean) -> Unit = {},
  serverInfo: ServerInfo,
  routeHandlerMap: Map<KClass<*>, RouteHandler<*>>,
  libraryService: LibraryService,
) : EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> {
  return embeddedServer(
    factory = Netty,
    port = serverInfo.port,
    host = "0.0.0.0",
    module = {
      install(Resources)
      install(CallLogging) {
        level = when (serverInfo.logLevel) {
          ApplicationLogLevel.NONE -> Level.WARN
          ApplicationLogLevel.INFO -> Level.INFO
          ApplicationLogLevel.VERBOSE -> Level.DEBUG
        }
      }
      install(ContentNegotiation) {
        json()
      }
      routing {
        get<Update> {
          routeHandlerMap.handleRoute(it)
          onUpdate(it.overwrite ?: false)
        }

        get<DownloadHistory> { routeHandlerMap.handleRoute(it) }
        get<DownloadHistory.Isbn> { routeHandlerMap.handleRoute(it) }
        delete<DownloadHistory.Isbn> { routeHandlerMap.handleRoute(it) }

        head("/") {
          call.response.headers.append(
            "App-Hash",
            "${serverInfo.hashCode()}"
          )
          call.respond("")
        }
        get("/") {
          val html = indexHtml
          if (html == null) {
            call.respondText("Web page not found", status = HttpStatusCode.NotFound)
          } else {
            call.respondText(html, ContentType.Text.Html)
          }
        }

        route("/api") {
          get("/library") {
            call.respond(libraryService.library())
          }

          post("/refresh") {
            libraryService.refresh()
            call.respond(HttpStatusCode.Accepted)
          }

          post("/download") {
            val body = call.receiveOrBadRequest<IsbnsRequest>() ?: return@post
            val queued = call.badRequestOnIllegalArgument { libraryService.download(body.isbns) }
              ?: return@post
            call.respond(HttpStatusCode.Accepted, QueuedResponse(queued))
          }

          post("/ignore") {
            val body = call.receiveOrBadRequest<IsbnsRequest>() ?: return@post
            call.badRequestOnIllegalArgument { libraryService.ignore(body.isbns) } ?: return@post
            call.respond(HttpStatusCode.NoContent)
          }

          post("/unignore") {
            val body = call.receiveOrBadRequest<IsbnsRequest>() ?: return@post
            call.badRequestOnIllegalArgument { libraryService.unignore(body.isbns) } ?: return@post
            call.respond(HttpStatusCode.NoContent)
          }

          post("/dismiss-match") {
            val body = call.receiveOrBadRequest<IsbnsRequest>() ?: return@post
            call.badRequestOnIllegalArgument { libraryService.dismissMatch(body.isbns) } ?: return@post
            call.respond(HttpStatusCode.NoContent)
          }

          post("/forget") {
            val body = call.receiveOrBadRequest<IsbnsRequest>() ?: return@post
            call.badRequestOnIllegalArgument { libraryService.forget(body.isbns) } ?: return@post
            call.respond(HttpStatusCode.NoContent)
          }

          post("/mark-existing") {
            val body = call.receiveOrBadRequest<MarkExistingRequest>() ?: return@post
            call.badRequestOnIllegalArgument { libraryService.markExisting(body.items) } ?: return@post
            call.respond(HttpStatusCode.NoContent)
          }
        }
      }
    }
  )
}

/**
 * Reads the request body, answering 400 with a plain text message when it cannot be decoded.
 */
private suspend inline fun <reified T : Any> ApplicationCall.receiveOrBadRequest(): T? = try {
  receive<T>()
} catch (e: CancellationException) {
  throw e
} catch (e: Exception) {
  respondText(
    "Malformed request body: ${e.message ?: "could not read JSON"}",
    status = HttpStatusCode.BadRequest,
  )
  null
}

/**
 * Runs [block], answering 400 with the exception message when it rejects its input.
 */
private suspend fun <T> ApplicationCall.badRequestOnIllegalArgument(block: suspend () -> T): T? = try {
  block()
} catch (e: IllegalArgumentException) {
  respondText(e.message ?: "Bad request", status = HttpStatusCode.BadRequest)
  null
}

@Suppress("UNCHECKED_CAST")
context(routingContext: RoutingContext)
suspend inline fun <reified T: Any> Map<KClass<*>, RouteHandler<*>>.handleRoute(route: T) {
  (getValue(T::class) as RouteHandler<T>).handle(route)
}
