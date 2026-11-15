package com.argent.gateway

import com.argent.gateway.api.ErrorResponse
import com.argent.gateway.api.DeviceNotificationTokenRequest
import com.argent.gateway.api.AccountDeletionRequest
import com.argent.gateway.api.AccountEmailRequest
import com.argent.gateway.api.PasswordResetRequest
import com.argent.gateway.api.GoogleAuthConfigResponse
import com.argent.gateway.api.GoogleLoginRequest
import com.argent.gateway.api.GoogleNonceResponse
import com.argent.gateway.api.InvitationRegistrationRequest
import com.argent.gateway.api.LoginRequest
import com.argent.gateway.api.RefreshRequest
import com.argent.gateway.api.RegisterRequest
import com.argent.gateway.api.TokenResponse
import com.argent.gateway.auth.AuthService
import com.argent.gateway.auth.AccountActionPurpose
import com.argent.gateway.auth.AccountMailSender
import com.argent.gateway.auth.GoogleIdentityService
import com.argent.gateway.ratelimit.RedisRateLimiter
import com.argent.gateway.config.AppConfig
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.delete
import io.ktor.http.ContentType
import io.ktor.server.auth.authenticate
import org.slf4j.LoggerFactory

internal fun Route.publicAuthRoutes(
    config: AppConfig,
    auth: AuthService,
    googleIdentity: GoogleIdentityService,
    emailSender: AccountMailSender,
    limiter: RedisRateLimiter? = null,
    seedPublicPaperBalance: (String) -> Unit,
    seedBalanceForTrader: (String) -> Unit,
) {
    get("/api/v1/auth/google/config") {
        call.respond(
            GoogleAuthConfigResponse(
                googleIdentity.configured(),
                config.googleWebClientId,
                config.googleDesktopClientId,
            ),
        )
    }
    get("/api/v1/auth/google/nonce") {
        if (!googleIdentity.configured()) {
            return@get call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse("Google ile giriş için OAuth istemci kimliklerini yapılandırın"),
            )
        }
        call.respond(GoogleNonceResponse(googleIdentity.issueNonce()))
    }
    post("/api/v1/auth/register") {
        if (!config.publicSignupEnabled) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse("Yeni hesap kaydı şu anda kapalı"),
            )
        }
        val body = call.receive<RegisterRequest>()
        val deviceId = call.request.headers["X-Argent-Device"]?.takeIf { it.length in 8..128 }
        if (limiter != null && deviceId != null && !limiter.allow("auth:signup-device:${sha256(deviceId)}", 5, 86_400)) {
            return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Bu cihazdan bugün çok fazla hesap oluşturuldu."))
        }
        // Without SMTP there is no way to deliver a verification link; accounts are then verified on creation
        // so that new users can trade and join contests immediately.
        val result = auth.registerPublic(body.email, body.password, body.displayName, emailVerified = !emailSender.configured)
        runCatching { seedPublicPaperBalance(result.user.id) }
            .onFailure { LoggerFactory.getLogger("ArgentAuth").error("Starting balance could not be credited for {}", result.user.id, it) }
        if (emailSender.configured) {
            runCatching {
                auth.issueAccountActionLink(body.email, AccountActionPurpose.VERIFY_EMAIL)?.let {
                    emailSender.sendActionLink(it, AccountActionPurpose.VERIFY_EMAIL)
                }
            }.onFailure { LoggerFactory.getLogger("ArgentAuth").warn("Verification email failed: {}", it.message) }
        }
        val tokens = result.tokens
        call.respond(
            HttpStatusCode.Created,
            TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds),
        )
    }
    post("/api/v1/auth/google") {
        val body = call.receive<GoogleLoginRequest>()
        val profile = googleIdentity.verify(body.idToken, body.nonce)
        val deviceId = call.request.headers["X-Argent-Device"]?.takeIf { it.length in 8..128 }
        val result = auth.loginWithGoogle(profile, deviceId, allowCreate = config.publicSignupEnabled)
        if (deviceId != null) notifyNewDevice(auth, emailSender, result.accountId, deviceId)
        // Idempotent: also repairs accounts created before the balance was credited.
        runCatching { seedBalanceForTrader(result.tokens.accessToken) }
            .onFailure { LoggerFactory.getLogger("ArgentAuth").error("Starting balance could not be credited for {}", result.accountId, it) }
        val tokens = result.tokens
        call.respond(TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds))
    }
    post("/api/v1/auth/register/invitation") {
        val body = call.receive<InvitationRegistrationRequest>()
        val tokens = auth.registerFromInvitation(body.email, body.password, body.displayName, body.token)
        call.respond(
            HttpStatusCode.Created,
            TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds),
        )
    }
    post("/api/v1/auth/login") {
        val body = call.receive<LoginRequest>()
        val deviceId = call.request.headers["X-Argent-Device"]?.takeIf { it.length in 8..128 }
        val emailKey = sha256(body.email.trim().lowercase())
        if (limiter != null && !limiter.allow("auth:account:$emailKey", 10)) {
            return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Çok fazla giriş denemesi; daha sonra tekrar deneyin."))
        }
        if (limiter != null && deviceId != null && !limiter.allow("auth:device:${sha256(deviceId)}", 20)) {
            return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Bu cihazdan çok fazla giriş denemesi yapıldı."))
        }
        val tokens = auth.login(body.email, body.password, deviceId)
        if (deviceId != null) {
            val userId = com.auth0.jwt.JWT.decode(tokens.accessToken).subject
            notifyNewDevice(auth, emailSender, userId, deviceId)
        }
        runCatching { seedBalanceForTrader(tokens.accessToken) }
            .onFailure { LoggerFactory.getLogger("ArgentAuth").error("Starting balance could not be credited", it) }
        call.respond(TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds))
    }
    post("/api/v1/auth/refresh") {
        val body = call.receive<RefreshRequest>()
        val tokens = auth.refresh(body.refreshToken)
        // Idempotent: tops up accounts whose session predates a newly introduced starting balance.
        runCatching { seedBalanceForTrader(tokens.accessToken) }
            .onFailure { LoggerFactory.getLogger("ArgentAuth").warn("Starting balance check failed on refresh", it) }
        call.respond(TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds))
    }
    post("/api/v1/auth/logout") {
        val body = call.receive<RefreshRequest>()
        call.respond(mapOf("revoked" to auth.revokeRefreshToken(body.refreshToken)))
    }
    authenticate("auth") {
        post("/api/v1/devices/notifications") {
            val principal = call.requireArgentPrincipal()
            val deviceId = call.request.headers["X-Argent-Device"]?.takeIf { it.length in 8..128 }
                ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Geçersiz cihaz kimliği"))
            val body = call.receive<DeviceNotificationTokenRequest>()
            if (body.provider != "FCM" || body.token.length !in 20..4096) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Geçersiz bildirim tokenı"))
            }
            runCatching { auth.registerNotificationToken(principal.userId, deviceId, body.token, body.provider) }
                .onFailure { return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Bildirim cihazı kaydedilemedi")) }
            call.respond(mapOf("registered" to true))
        }
        delete("/api/v1/devices/notifications") {
            val principal = call.requireArgentPrincipal()
            val deviceId = call.request.headers["X-Argent-Device"]?.takeIf { it.length in 8..128 }
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Geçersiz cihaz kimliği"))
            call.respond(mapOf("removed" to (auth.removeNotificationToken(principal.userId, deviceId) > 0)))
        }
        delete("/api/v1/auth/sessions/{deviceId}") {
            val principal = call.requireArgentPrincipal()
            val deviceId = call.parameters["deviceId"]?.takeIf { it.length in 8..128 }
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Geçersiz cihaz kimliği"))
            call.respond(mapOf("revokedSessions" to auth.revokeDeviceSessions(principal.userId, deviceId)))
        }
        delete("/api/v1/account") {
            val principal = call.requireArgentPrincipal()
            val body = call.receive<AccountDeletionRequest>()
            if (!auth.verifyPassword(principal.userId, body.password)) {
                return@delete call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Parola doğrulanamadı"))
            }
            if (!auth.deleteAccount(principal.userId)) {
                return@delete call.respond(HttpStatusCode.Conflict, ErrorResponse("Hesap silinemedi"))
            }
            call.respond(mapOf("deleted" to true, "ledgerRetained" to true))
        }
    }

    post("/api/v1/auth/email/verification/request") {
        if (!emailSender.configured) return@post call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("E-posta hizmeti yapılandırılmamış"))
        val body = call.receive<AccountEmailRequest>()
        auth.issueAccountActionLink(body.email, AccountActionPurpose.VERIFY_EMAIL)?.let {
            emailSender.sendActionLink(it, AccountActionPurpose.VERIFY_EMAIL)
        }
        call.respond(mapOf("message" to "E-posta doğrulama bağlantısı gönderildiyse kısa süre içinde ulaşır"))
    }
    post("/api/v1/auth/password/forgot") {
        if (!emailSender.configured) return@post call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("E-posta hizmeti yapılandırılmamış"))
        val body = call.receive<AccountEmailRequest>()
        auth.issueAccountActionLink(body.email, AccountActionPurpose.RESET_PASSWORD)?.let {
            emailSender.sendActionLink(it, AccountActionPurpose.RESET_PASSWORD)
        }
        call.respond(mapOf("message" to "Hesap uygunsa parola sıfırlama bağlantısı gönderilir"))
    }
    post("/api/v1/auth/password/reset") {
        val body = call.receive<PasswordResetRequest>()
        if (!auth.resetPassword(body.token, body.newPassword)) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Bağlantı geçersiz, süresi dolmuş veya kullanılmış"))
        call.respond(mapOf("reset" to true))
    }
    post("/api/v1/auth/account-deletion/request") {
        if (!emailSender.configured) return@post call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("E-posta hizmeti yapılandırılmamış"))
        val body = call.receive<AccountEmailRequest>()
        auth.issueAccountActionLink(body.email, AccountActionPurpose.DELETE_ACCOUNT)?.let {
            emailSender.sendActionLink(it, AccountActionPurpose.DELETE_ACCOUNT)
        }
        call.respond(mapOf("message" to "Hesap uygunsa silme onay bağlantısı gönderilir"))
    }
    get("/account-deletion") {
        call.respondText(accountDeletionRequestPage, ContentType.Text.Html)
    }
    post("/account-deletion") {
        if (!emailSender.configured) return@post call.respond(HttpStatusCode.ServiceUnavailable, "E-posta hizmeti yapılandırılmamış")
        val email = call.receiveParameters()["email"].orEmpty()
        auth.issueAccountActionLink(email, AccountActionPurpose.DELETE_ACCOUNT)?.let {
            emailSender.sendActionLink(it, AccountActionPurpose.DELETE_ACCOUNT)
        }
        call.respondText("<p>Hesap uygunsa, silme onayı e-posta adresine gönderildi.</p>", ContentType.Text.Html)
    }
    get("/account/verify") { call.respondText(actionPage("E-posta adresini doğrula", "/account/verify"), ContentType.Text.Html) }
    post("/account/verify") {
        val token = call.receiveParameters()["token"].orEmpty()
        val verified = auth.verifyEmail(token)
        call.respondText(if (verified) "<h1>E-posta doğrulandı</h1>" else "<h1>Bağlantı geçersiz veya süresi dolmuş</h1>", ContentType.Text.Html)
    }
    get("/account/reset-password") { call.respondText(passwordResetPage, ContentType.Text.Html) }
    post("/account/reset-password") {
        val form = call.receiveParameters()
        val password = form["password"].orEmpty()
        val reset = runCatching { auth.resetPassword(form["token"].orEmpty(), password) }.getOrDefault(false)
        call.respondText(if (reset) "<h1>Parola güncellendi</h1>" else "<h1>Bağlantı geçersiz veya parola koşulları sağlanmadı</h1>", ContentType.Text.Html)
    }
    get("/account/delete") { call.respondText(actionPage("Hesap silmeyi onayla", "/account/delete"), ContentType.Text.Html) }
    post("/account/delete") {
        val token = call.receiveParameters()["token"].orEmpty()
        val deleted = auth.deleteAccountByToken(token)
        call.respondText(if (deleted) "<h1>Hesap silme talebi tamamlandı</h1><p>Ledger kayıtları saklama politikası kapsamında tutulur; profil bilgileri ve bildirim cihazları silindi.</p>" else "<h1>Bağlantı geçersiz veya süresi dolmuş</h1>", ContentType.Text.Html)
    }
}

private fun notifyNewDevice(auth: AuthService, sender: AccountMailSender, userId: String, deviceId: String) {
    if (!sender.configured || !auth.rememberDevice(userId, deviceId)) return
    auth.getUser(userId)?.email?.let { email ->
        runCatching { sender.sendSecurityNotice(email, "A new device signed in to your ARGENT account. If this was not you, reset your password.") }
            .onFailure { LoggerFactory.getLogger("ArgentAuth").warn("Could not send new-device security notice: {}", it.message) }
    }
}

private fun sha256(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

private val accountDeletionRequestPage = """
<!doctype html><html lang="tr"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>ARGENT hesap silme</title><h1>ARGENT hesabını sil</h1>
<p>Hesabına bağlı e-posta adresini gir. Silme bağlantısı gönderilirse onaylaman gerekir. Finansal ledger ve denetim kayıtları saklama politikasına göre korunur; profil verisi ve cihaz bildirim kayıtları kaldırılır.</p>
<form method="post"><label>E-posta <input type="email" name="email" required></label><button type="submit">Silme bağlantısı gönder</button></form></html>
""".trimIndent()

private fun actionPage(title: String, action: String): String = """
<!doctype html><html lang="tr"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>$title</title><h1>$title</h1><form method="post" action="$action"><input type="hidden" name="token" id="token"><button type="submit">Onayla</button></form>
<script>document.getElementById('token').value=new URLSearchParams(location.search).get('token')||'';</script></html>
""".trimIndent()

private val passwordResetPage = """
<!doctype html><html lang="tr"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>ARGENT parola sıfırlama</title><h1>Yeni parola belirle</h1>
<form method="post"><input type="hidden" name="token" id="token"><label>Yeni parola (en az 12 karakter) <input type="password" name="password" minlength="12" required></label><button type="submit">Parolayı güncelle</button></form>
<script>document.getElementById('token').value=new URLSearchParams(location.search).get('token')||'';</script></html>
""".trimIndent()
