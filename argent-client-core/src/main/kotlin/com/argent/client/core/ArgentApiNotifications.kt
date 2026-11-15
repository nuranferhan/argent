package com.argent.client.core

import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.client.statement.bodyAsText

suspend fun ArgentApi.registerNotificationToken(token: String) {
    val response = client.post("$baseUrl/api/v1/devices/notifications") {
        contentType(ContentType.Application.Json)
        this@registerNotificationToken.token?.let { header("Authorization", "Bearer $it") }
        header("X-Argent-Device", deviceId)
        setBody(DeviceNotificationTokenRequestDto(token))
    }
    if (!response.status.isSuccess()) fail(response.bodyAsText())
}

suspend fun ArgentApi.unregisterNotificationToken() {
    val response = client.delete("$baseUrl/api/v1/devices/notifications") {
        token?.let { header("Authorization", "Bearer $it") }
        header("X-Argent-Device", deviceId)
    }
    if (!response.status.isSuccess()) fail(response.bodyAsText())
}
