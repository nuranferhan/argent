package com.argent.gateway.auth

import com.argent.gateway.config.AppConfig
import jakarta.mail.Authenticator
import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import java.util.Properties

internal interface AccountMailSender {
    val configured: Boolean
    fun sendActionLink(link: AccountActionLink, purpose: AccountActionPurpose)
    fun sendSecurityNotice(email: String, message: String)
}

internal class AccountEmailSender(private val config: AppConfig) : AccountMailSender {
    override
    val configured: Boolean get() = config.smtpHost != null && config.smtpFrom != null && config.publicBaseUrl != null

    override fun sendActionLink(link: AccountActionLink, purpose: AccountActionPurpose) {
        check(configured) { "SMTP is not configured" }
        val base = config.publicBaseUrl!!
        val (subject, body) = when (purpose) {
            AccountActionPurpose.VERIFY_EMAIL -> "Verify your ARGENT email" to
                "Verify your ARGENT email within 24 hours: $base/account/verify?token=${link.token}"
            AccountActionPurpose.RESET_PASSWORD -> "Reset your ARGENT password" to
                "Reset your ARGENT password within 30 minutes: $base/account/reset-password?token=${link.token}"
            AccountActionPurpose.DELETE_ACCOUNT -> "Confirm ARGENT account deletion" to
                "Confirm deletion of your ARGENT account within 24 hours: $base/account/delete?token=${link.token}. Ledger and audit records are retained as required; account profile and device notification tokens are removed."
        }
        val properties = Properties().apply {
            put("mail.smtp.host", config.smtpHost)
            put("mail.smtp.port", config.smtpPort.toString())
            put("mail.smtp.auth", (config.smtpUsername != null).toString())
            put("mail.smtp.starttls.enable", "true")
            put("mail.smtp.starttls.required", "true")
            // Off by default in Jakarta Mail 2.0: without it any valid certificate is accepted (MITM).
            put("mail.smtp.ssl.checkserveridentity", "true")
            put("mail.smtp.connectiontimeout", "10000")
            put("mail.smtp.timeout", "10000")
            put("mail.smtp.writetimeout", "10000")
        }
        val session = Session.getInstance(properties, if (config.smtpUsername != null) object : Authenticator() {
            override fun getPasswordAuthentication() = PasswordAuthentication(config.smtpUsername, config.smtpPassword)
        } else null)
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(config.smtpFrom))
            setRecipients(Message.RecipientType.TO, InternetAddress.parse(link.email, false))
            setSubject(subject, Charsets.UTF_8.name())
            setText("$body\n\nIf you did not request this, ignore this message.", Charsets.UTF_8.name())
        }
        Transport.send(message)
    }

    override fun sendSecurityNotice(email: String, message: String) {
        check(configured) { "SMTP is not configured" }
        val properties = Properties().apply {
            put("mail.smtp.host", config.smtpHost)
            put("mail.smtp.port", config.smtpPort.toString())
            put("mail.smtp.auth", (config.smtpUsername != null).toString())
            put("mail.smtp.starttls.enable", "true")
            put("mail.smtp.starttls.required", "true")
            // Off by default in Jakarta Mail 2.0: without it any valid certificate is accepted (MITM).
            put("mail.smtp.ssl.checkserveridentity", "true")
            put("mail.smtp.connectiontimeout", "10000")
            put("mail.smtp.timeout", "10000")
            put("mail.smtp.writetimeout", "10000")
        }
        val session = Session.getInstance(properties, if (config.smtpUsername != null) object : Authenticator() {
            override fun getPasswordAuthentication() = PasswordAuthentication(config.smtpUsername, config.smtpPassword)
        } else null)
        MimeMessage(session).apply {
            setFrom(InternetAddress(config.smtpFrom))
            setRecipients(Message.RecipientType.TO, InternetAddress.parse(email, false))
            setSubject("ARGENT account security notice", Charsets.UTF_8.name())
            setText("$message\n\nIf this was not you, reset your password and contact support.", Charsets.UTF_8.name())
        }.also(Transport::send)
    }
}
