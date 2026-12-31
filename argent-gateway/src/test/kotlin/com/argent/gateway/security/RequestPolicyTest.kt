package com.argent.gateway.security

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RequestPolicyTest : FunSpec({
    test("path tricks cannot escape the login bucket") {
        listOf("//api/v1/auth/login", "/api/v1//auth/login/", "/api/v1/auth/%6Cogin").forEach {
            RequestPolicy.rateLimitFor(RequestPolicy.normalizePath(it), "POST") shouldBe ("auth:login" to 60)
        }
    }

    test("the HTML deletion form shares the strict e-mail limit") {
        RequestPolicy.rateLimitFor("/account-deletion", "POST") shouldBe ("auth:account-deletion" to 3)
    }

    test("oversized and chunked bodies are refused") {
        RequestPolicy.checkBody("/api/v1/orders", "POST", "1000", null) shouldBe RequestPolicy.BodyCheck.OK
        RequestPolicy.checkBody("/api/v1/orders", "POST", "999999999", null) shouldBe RequestPolicy.BodyCheck.TOO_LARGE
        RequestPolicy.checkBody("/api/v1/orders", "POST", null, "chunked") shouldBe RequestPolicy.BodyCheck.LENGTH_REQUIRED
        RequestPolicy.checkBody("/api/v1/admin/market-data/bist/replay", "POST", "3000000", null) shouldBe RequestPolicy.BodyCheck.OK
    }
})
