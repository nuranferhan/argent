package com.argent.gateway.config

import com.argent.market.MarketFeedMode

data class AppConfig(
    val port: Int,
    val bindHost: String,
    val corsHosts: List<String>,
    val env: String,
    val jdbcUrl: String,
    val dbUser: String,
    val dbPass: String,
    val jwtSecret: String,
    val redisUrl: String,
    val rabbitUrl: String?,
    val bootstrapAdminEmail: String?,
    val bootstrapAdminPassword: String?,
    val seedMarketMaker: Boolean,
    val seedDemoFunds: Boolean,
    val marketFeedMode: MarketFeedMode,
    val bistSimulationEnabled: Boolean,
    val usSimulationEnabled: Boolean,
    val marketMakerPassword: String,
    val binanceSpotTestnetApiKey: String?,
    val binanceSpotTestnetSecret: String?,
    val publicSignupEnabled: Boolean = true,
    val googleWebClientId: String? = null,
    val googleDesktopClientId: String? = null,
    val trustedProxyCidrs: List<String> = emptyList(),
    val observabilityToken: String? = null,
    val smtpHost: String? = null,
    val smtpPort: Int = 587,
    val smtpUsername: String? = null,
    val smtpPassword: String? = null,
    val smtpFrom: String? = null,
    val publicBaseUrl: String? = null,
    val jwtKeyId: String = "v1",
    val maxOrderPriceDeviationPct: java.math.BigDecimal = java.math.BigDecimal("20"),
) {
    val isDev: Boolean get() = env == "dev"
    val googleOAuthClientIds: Set<String> get() = setOfNotNull(googleWebClientId, googleDesktopClientId)

    companion object {
        fun load(envVars: Map<String, String> = System.getenv()): AppConfig {
            val env = (envVars["ARGENT_ENV"] ?: "dev").trim().lowercase()
            val priceDeviation = envVars["MAX_ORDER_PRICE_DEVIATION_PCT"]?.toBigDecimalOrNull() ?: java.math.BigDecimal("20")
            require(priceDeviation.signum() > 0 && priceDeviation <= java.math.BigDecimal("100")) {
                "MAX_ORDER_PRICE_DEVIATION_PCT must be between 0 and 100"
            }
            require(env in setOf("dev", "test", "staging", "prod", "production")) {
                "ARGENT_ENV must be one of: dev, test, staging, prod, production"
            }
            val jwt =
                envVars["JWT_SECRET"]?.takeIf(String::isNotBlank)
                    ?: if (env == "dev") {
                        java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString()
                    } else {
                        error("JWT_SECRET environment variable is required (min 32 chars)")
                    }
            require(
                jwt.length >= 32 && jwt.none(Char::isWhitespace),
            ) { "JWT_SECRET must be at least 32 non-whitespace characters" }
            val dbPass = envVars["DB_PASS"] ?: "argent"
            val redisUrl = envVars["REDIS_URL"] ?: "redis://127.0.0.1:6379"
            val rabbitUrl = envVars["RABBITMQ_URL"]
            val configuredCorsHosts = envVars["ARGENT_CORS_HOSTS"]?.takeIf(String::isNotBlank)
            val corsSource =
                configuredCorsHosts
                    ?: if (env == "dev") "localhost:3000,127.0.0.1:3000,localhost:5173,127.0.0.1:5173" else ""
            val corsHosts =
                corsSource
                    .split(',').map(String::trim).filter(String::isNotEmpty)
            val bootstrapEmail = envVars["BOOTSTRAP_ADMIN_EMAIL"]?.takeIf(String::isNotBlank)
            val bootstrapPassword = envVars["BOOTSTRAP_ADMIN_PASSWORD"]?.takeIf(String::isNotBlank)
            val smtpHost = envVars["SMTP_HOST"]?.takeIf(String::isNotBlank)
            val smtpUsername = envVars["SMTP_USERNAME"]?.takeIf(String::isNotBlank)
            val smtpPassword = envVars["SMTP_PASSWORD"]?.takeIf(String::isNotBlank)
            val smtpFrom = envVars["SMTP_FROM"]?.takeIf(String::isNotBlank)
            val publicBaseUrl = envVars["PUBLIC_BASE_URL"]?.trimEnd('/')?.takeIf(String::isNotBlank)
            require((smtpHost == null) == (smtpFrom == null)) { "Set both SMTP_HOST and SMTP_FROM" }
            require((smtpUsername == null) == (smtpPassword == null)) { "Set both SMTP_USERNAME and SMTP_PASSWORD" }
            require(smtpHost == null || publicBaseUrl != null) { "PUBLIC_BASE_URL is required when SMTP is configured" }
            if (env != "dev") {
                require(jwt != "argent-dev-secret-change-me-in-prod-32chars") {
                    "Production JWT_SECRET must not use the development value"
                }
                require(dbPass.length >= 24 && dbPass != "argent") {
                    "Production DB_PASS must be a unique secret of at least 24 characters"
                }
                require(urlPassword(redisUrl).length >= 24 && urlPassword(redisUrl) != "argent") {
                    "Production REDIS_URL must include a unique authentication password of at least 24 characters"
                }
                require(urlPassword(rabbitUrl).length >= 24 && urlPassword(rabbitUrl) != "argent") {
                    "Production RABBITMQ_URL must include a unique authentication password of at least 24 characters"
                }
                val grafanaPassword = envVars["GRAFANA_ADMIN_PASSWORD"].orEmpty()
                require(grafanaPassword.length >= 24 && grafanaPassword != "argent") {
                    "Production GRAFANA_ADMIN_PASSWORD must be a unique secret of at least 24 characters"
                }
                require(
                    configuredCorsHosts != null && corsHosts.isNotEmpty(),
                ) { "Production ARGENT_CORS_HOSTS must be set explicitly" }
                require(envVars["OBSERVABILITY_TOKEN"].orEmpty().length >= 32) {
                    "Production OBSERVABILITY_TOKEN must be at least 32 characters"
                }
                require((bootstrapEmail == null) == (bootstrapPassword == null)) {
                    "Set both BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD, or neither"
                }
                require(bootstrapPassword == null || bootstrapPassword.length >= 12) {
                    "Production bootstrap administrator password must be at least 12 characters"
                }
            }
            val simulationDefaults = env == "dev"
            val seedMarketMaker =
                (envVars["SEED_MARKET_MAKER"] ?: simulationDefaults.toString()).toBooleanStrictOrNull()
                    ?: error("SEED_MARKET_MAKER must be true or false")
            val seedDemoFunds =
                (envVars["SEED_DEMO_FUNDS"] ?: simulationDefaults.toString()).toBooleanStrictOrNull()
                    ?: error("SEED_DEMO_FUNDS must be true or false")
            val requestedMarketFeedMode =
                runCatching {
                    MarketFeedMode.valueOf((envVars["MARKET_DATA_MODE"] ?: "SIMULATED").trim().uppercase())
                }.getOrElse {
                    error("MARKET_DATA_MODE must be SIMULATED or BINANCE_PUBLIC")
                }
            val marketDataLicenseConfirmed =
                envVars["MARKET_DATA_LICENSE_CONFIRMED"]?.toBooleanStrictOrNull()
                    ?: if (envVars["MARKET_DATA_LICENSE_CONFIRMED"] == null) false
                    else error("MARKET_DATA_LICENSE_CONFIRMED must be true or false")
            val marketFeedMode =
                if (requestedMarketFeedMode == MarketFeedMode.BINANCE_PUBLIC && !marketDataLicenseConfirmed) {
                    MarketFeedMode.SIMULATED
                } else {
                    requestedMarketFeedMode
                }
            fun simulationSwitch(name: String) =
                envVars[name]?.toBooleanStrictOrNull()
                    ?: if (envVars[name] == null) true else error("$name must be true or false")
            val bistSimulationEnabled = simulationSwitch("BIST_SIMULATION_ENABLED")
            val usSimulationEnabled = simulationSwitch("US_SIMULATION_ENABLED")
            val binanceTestnetKey = envVars["BINANCE_SPOT_TESTNET_API_KEY"]?.takeIf(String::isNotBlank)
            val binanceTestnetSecret = envVars["BINANCE_SPOT_TESTNET_SECRET"]?.takeIf(String::isNotBlank)
            require((binanceTestnetKey == null) == (binanceTestnetSecret == null)) {
                "Set both BINANCE_SPOT_TESTNET_API_KEY and BINANCE_SPOT_TESTNET_SECRET, or neither"
            }
            require(env == "dev" || binanceTestnetKey == null) {
                "Binance Spot Testnet credentials are allowed only in local development"
            }
            // Paper balances are virtual, so the synthetic liquidity provider may also run outside dev, but only when
            // ARGENT_SYNTHETIC_LIQUIDITY=true is set explicitly. Demo funds for the admin account stay dev-only.
            val syntheticLiquidity =
                (envVars["ARGENT_SYNTHETIC_LIQUIDITY"] ?: "false").toBooleanStrictOrNull()
                    ?: error("ARGENT_SYNTHETIC_LIQUIDITY must be true or false")
            require(env == "dev" || (!seedDemoFunds && (!seedMarketMaker || syntheticLiquidity))) {
                "Demo funds are allowed only when ARGENT_ENV=dev; the market maker needs ARGENT_ENV=dev or ARGENT_SYNTHETIC_LIQUIDITY=true"
            }
            require(!seedMarketMaker || seedDemoFunds || syntheticLiquidity) {
                "SEED_MARKET_MAKER requires SEED_DEMO_FUNDS=true in development or ARGENT_SYNTHETIC_LIQUIDITY=true"
            }
            require(env == "dev" || !seedMarketMaker || envVars["MARKET_MAKER_PASSWORD"].orEmpty().length >= 16) {
                "MARKET_MAKER_PASSWORD must be at least 16 characters when the market maker runs outside dev"
            }
            return AppConfig(
                port = envVars["PORT"]?.toIntOrNull() ?: 8080,
                bindHost = envVars["ARGENT_BIND_HOST"] ?: "127.0.0.1",
                corsHosts = corsHosts,
                env = env,
                jdbcUrl = envVars["JDBC_URL"] ?: "jdbc:postgresql://localhost:5432/argent",
                dbUser = envVars["DB_USER"] ?: "argent",
                dbPass = dbPass,
                jwtSecret = jwt,
                jwtKeyId = envVars["JWT_KEY_ID"]?.takeIf(String::isNotBlank) ?: "v1",
                maxOrderPriceDeviationPct = priceDeviation,
                redisUrl = redisUrl,
                rabbitUrl = rabbitUrl,
                bootstrapAdminEmail = bootstrapEmail,
                bootstrapAdminPassword = bootstrapPassword,
                seedMarketMaker = seedMarketMaker,
                seedDemoFunds = seedDemoFunds,
                marketFeedMode = marketFeedMode,
                bistSimulationEnabled = bistSimulationEnabled,
                usSimulationEnabled = usSimulationEnabled,
                marketMakerPassword =
                    envVars["MARKET_MAKER_PASSWORD"]
                        ?.takeIf(String::isNotBlank)
                        ?: java.util.UUID.randomUUID().toString() + "aA1!",
                binanceSpotTestnetApiKey = binanceTestnetKey,
                binanceSpotTestnetSecret = binanceTestnetSecret,
                publicSignupEnabled =
                    (envVars["PUBLIC_SIGNUP_ENABLED"] ?: "true").toBooleanStrictOrNull()
                        ?: error("PUBLIC_SIGNUP_ENABLED must be true or false"),
                googleWebClientId = envVars["GOOGLE_WEB_CLIENT_ID"]?.takeIf(String::isNotBlank),
                googleDesktopClientId = envVars["GOOGLE_DESKTOP_CLIENT_ID"]?.takeIf(String::isNotBlank),
                trustedProxyCidrs =
                    envVars["TRUSTED_PROXY_CIDRS"].orEmpty().split(
                        ",",
                    ).map(String::trim).filter(String::isNotBlank),
                observabilityToken = envVars["OBSERVABILITY_TOKEN"]?.takeIf(String::isNotBlank),
                smtpHost = smtpHost,
                smtpPort = envVars["SMTP_PORT"]?.toIntOrNull() ?: 587,
                smtpUsername = smtpUsername,
                smtpPassword = smtpPassword,
                smtpFrom = smtpFrom,
                publicBaseUrl = publicBaseUrl,
            )
        }

        private fun urlPassword(url: String?): String =
            runCatching {
                java.net.URI(url).userInfo?.substringAfter(':', "").orEmpty()
            }.getOrDefault("")
    }
}
