package com.jarvis.assistant.tools

object BlockedApps {

    private val BLOCKED_PACKAGE_PREFIXES = listOf(
        "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.nbu.paisa",
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.azure.authenticator",
        "com.duo.mobile",
        "com.onepassword",
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "com.lastpass",
        "com.dashlane",
        "keepass2android",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "com.coinbase",
        "com.binance",
        "com.robinhood"
    )

    private val BLOCKED_KEYWORDS = listOf(
        "bank", "banking", "payment", "paytm", "phonepe", "gpay", "bhim", "upi",
        "wallet", "venmo", "cashapp", "paypal", "zelle", "revolut", "monzo", "wise",
        "crypto", "coinbase", "binance", "robinhood", "trading", "brokerage",
        "authenticator", "totp", "authy", "duomobile",
        "password", "bitwarden", "1password", "onepassword", "lastpass", "dashlane", "keepass", "keychain"
    )

    private val SENSITIVE_FIELD_KEYWORDS = listOf(
        "password", "passcode", "pin code", "enter pin", "cvv", "cvc",
        "security code", "card number", "credit card", "debit card", "routing number",
        "account number", "ssn", "social security", "aadhaar", "passport"
    )

    private val RISKY_TAP_LABELS = listOf(
        "send", "post", "publish", "pay", "buy", "purchase", "order",
        "place order", "book", "checkout", "confirm payment", "transfer",
        "delete", "remove", "unsend"
    )

    fun isPackageOrNameBlocked(packageName: String?, appLabel: String? = null): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        val label = appLabel?.lowercase().orEmpty()
        if (pkg.isNotEmpty() && BLOCKED_PACKAGE_PREFIXES.any { pkg.startsWith(it) }) {
            return true
        }
        val combined = "$pkg $label"
        return BLOCKED_KEYWORDS.any { keyword ->
            Regex("\\b${Regex.escape(keyword)}\\b").containsMatchIn(combined) ||
                (pkg.isNotEmpty() && pkg.contains(keyword))
        }
    }

    fun isSensitiveField(isPasswordFlag: Boolean, label: String): Boolean {
        if (isPasswordFlag) return true
        val lower = label.lowercase()
        return SENSITIVE_FIELD_KEYWORDS.any { lower.contains(it) } ||
            Regex("\\bpin\\b").containsMatchIn(lower)
    }

    fun containsLuhnCardNumber(text: String): Boolean {
        val runs = Regex("(?:\\d[\\s-]?){13,19}").findAll(text)
        for (match in runs) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 13..19 && passesLuhn(digits)) {
                return true
            }
        }
        return false
    }

    fun isRiskyTapLabel(label: String): Boolean {
        val normalized = label.lowercase().trim()
        if (normalized.isEmpty() || normalized == "(no label)") return false
        return RISKY_TAP_LABELS.any { risky ->
            Regex("\\b${Regex.escape(risky)}\\b").containsMatchIn(normalized)
        }
    }

    private fun passesLuhn(digits: String): Boolean {
        var sum = 0
        var doubleIt = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (doubleIt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleIt = !doubleIt
        }
        return sum % 10 == 0
    }
}
