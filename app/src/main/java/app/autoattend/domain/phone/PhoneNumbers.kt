package app.autoattend.domain.phone

object RingDurations {
    val allowed: List<Int> = listOf(10, 15, 20, 30, 45)

    fun isAllowed(seconds: Int): Boolean = seconds in allowed
}

sealed interface PhoneValidation {
    data class Valid(val normalized: String) : PhoneValidation
    data class Invalid(val message: String) : PhoneValidation
}

object PhoneNumbers {
    const val EMERGENCY_MESSAGE = "Emergency numbers can't be used for attendance calls."

    private val wellKnownEmergency = setOf(
        "911",
        "112",
        "999",
        "000",
        "110",
        "119",
        "118",
        "100",
        "101",
        "102",
        "108",
        "190",
        "191",
        "192",
    )

    fun validate(raw: String): PhoneValidation {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return PhoneValidation.Invalid("Enter the phone number to call.")
        }
        val illegal = trimmed.any { character ->
            character != '+' && !character.isDigit() && !character.isWhitespace() && character !in "()-."
        }
        if (illegal || trimmed.count { it == '+' } > 1 || (trimmed.contains('+') && !trimmed.startsWith('+'))) {
            return PhoneValidation.Invalid("Use digits, spaces, dashes, and an optional leading +.")
        }
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length !in 6..15) {
            return PhoneValidation.Invalid("Enter a phone number with 6 to 15 digits.")
        }
        val normalized = if (trimmed.startsWith("+")) "+$digits" else digits
        return PhoneValidation.Valid(normalized)
    }

    fun isWellKnownEmergency(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        return digits in wellKnownEmergency
    }

    /**
     * Matches the same subscriber number across formatting differences.
     * Short numbers must match exactly so a prefix cannot pass as the scheduled number.
     */
    fun sameNumber(left: String?, right: String?): Boolean {
        if (left.isNullOrBlank() || right.isNullOrBlank()) return false
        val a = left.filter { it.isDigit() }
        val b = right.filter { it.isDigit() }
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return a.length >= 10 && b.length >= 10 && a.takeLast(10) == b.takeLast(10)
    }

    fun mask(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "No number"
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return "No number"
        if (digits.length <= 4) return "•".repeat(digits.length)
        val visible = digits.takeLast(4)
        val hiddenCount = (digits.length - 4).coerceAtMost(6)
        val plus = if (trimmed.startsWith("+")) "+" else ""
        return plus + "•".repeat(hiddenCount) + " " + visible
    }
}
