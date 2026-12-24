package com.aura.agent.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.agent.model.ParsedScreen
import com.aura.agent.model.UiNodeInfo
import org.json.JSONArray
import org.json.JSONObject

object UiTreeParser {

    // Banking, UPI, and wallet apps blocked when Privacy Shield is ON
    private val SENSITIVE_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "com.dreamplug.androidapp",               // CRED
        "com.csam.icici.bank.imobile",
        "com.sbi.lotusintouch",
        "com.snapwork.hdfc",
        "com.axis.mobile"
    )

    private val OTP_REGEX = Regex("\\b\\d{4,8}\\b")
    private val PHONE_REGEX = Regex("\\b\\+?91[\\s-]?[6-9]\\d{9}\\b|\\b[6-9]\\d{9}\\b")

    private val SENSITIVE_ACTION_WORDS = listOf(
        "pay now", "proceed to pay", "place order", "confirm payment",
        "send money", "upi pin", "enter pin", "card number", "cvv",
        "delete account", "transfer now"
    )

    fun parse(root: AccessibilityNodeInfo?, privacyShield: Boolean): ParsedScreen {
        val startMs = System.currentTimeMillis()
        val pkg = root?.packageName?.toString().orEmpty()

        if (root == null) {
            return ParsedScreen(
                packageName = pkg,
                nodes = emptyList(),
                compactJson = "[]",
                redactedCount = 0,
                isBlockedSensitiveApp = false,
                parseTimeMs = System.currentTimeMillis() - startMs,
                estimatedTokens = 10
            )
        }

        if (privacyShield && SENSITIVE_PACKAGES.contains(pkg)) {
            return ParsedScreen(
                packageName = pkg,
                nodes = emptyList(),
                compactJson = "[]",
                redactedCount = 1,
                isBlockedSensitiveApp = true,
                parseTimeMs = System.currentTimeMillis() - startMs,
                estimatedTokens = 12
            )
        }

        val collected = mutableListOf<UiNodeInfo>()
        var redactedCount = 0
        var nextId = 1

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22 || collected.size >= 140) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val validSize = rect.width() > 8 && rect.height() > 8

            var text = node.text?.toString()?.trim().orEmpty()
            var desc = node.contentDescription?.toString()?.trim().orEmpty()
            val isPassword = node.isPassword
            val isClickable = node.isClickable
            val isScrollable = node.isScrollable
            val isEditable = node.isEditable
            val viewId = node.viewIdResourceName?.substringAfterLast("/").orEmpty()
            val cls = node.className?.toString().orEmpty()

            if (privacyShield) {
                if (isPassword && text.isNotEmpty()) {
                    text = "[REDACTED_PASSWORD]"
                    redactedCount++
                }
                if (text.contains("otp", ignoreCase = true) || desc.contains("otp", ignoreCase = true)) {
                    text = OTP_REGEX.replace(text, "[OTP]")
                    redactedCount++
                }
                if (PHONE_REGEX.containsMatchIn(text)) {
                    text = PHONE_REGEX.replace(text, "[PHONE]")
                    redactedCount++
                }
            }

            val interesting = validSize && (
                text.isNotEmpty() || desc.isNotEmpty() || isClickable || isEditable || isScrollable
            )

            if (interesting) {
                collected.add(
                    UiNodeInfo(
                        id = nextId++,
                        text = text.take(80),
                        contentDesc = desc.take(60),
                        viewId = viewId.take(40),
                        className = cls.substringAfterLast("."),
                        bounds = Rect(rect),
                        isClickable = isClickable,
                        isScrollable = isScrollable,
                        isEditable = isEditable,
                        isPassword = isPassword
                    )
                )
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                traverse(child, depth + 1)
            }
        }

        traverse(root, 0)

        val jsonArr = JSONArray()
        collected.forEach { n ->
            jsonArr.put(JSONObject().apply {
                put("id", n.id)
                if (n.text.isNotEmpty()) put("t", n.text)
                if (n.contentDesc.isNotEmpty()) put("d", n.contentDesc)
                if (n.viewId.isNotEmpty()) put("v", n.viewId)
                put("c", n.className)
                put("xy", "${n.centerX},${n.centerY}")
                val flags = buildString {
                    if (n.isClickable) append("K")
                    if (n.isEditable) append("E")
                    if (n.isScrollable) append("S")
                    if (n.isPassword) append("P")
                }
                if (flags.isNotEmpty()) put("f", flags)
            })
        }

        val jsonStr = jsonArr.toString()
        val estTokens = (jsonStr.length / 4).coerceAtLeast(25)

        return ParsedScreen(
            packageName = pkg,
            nodes = collected,
            compactJson = jsonStr,
            redactedCount = redactedCount,
            isBlockedSensitiveApp = false,
            parseTimeMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            estimatedTokens = estTokens
        )
    }

    fun isSensitivePaymentOrCheckout(label: String): Boolean {
        val lower = label.lowercase()
        return SENSITIVE_ACTION_WORDS.any { lower.contains(it) }
    }
}
