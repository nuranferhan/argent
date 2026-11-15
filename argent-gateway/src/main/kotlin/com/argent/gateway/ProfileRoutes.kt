package com.argent.gateway

import com.argent.gateway.api.ErrorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/** Profile, level, league, streak and badges; the same screen serves normal users and administrators. */
internal fun Route.registerProfileRoutes(ctx: GatewayRouteContext) {
    authenticate("auth") {
        get("/api/v1/profile") {
            val p = call.requireArgentPrincipal()
            val english = call.request.queryParameters["language"]?.startsWith("en", ignoreCase = true) == true
            val user = ctx.auth.getUser(p.userId) ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found"))
            call.respond(ctx.gamification().profile(p.userId, p.accountId, user.displayName, user.email, p.role, english))
        }
    }
}
