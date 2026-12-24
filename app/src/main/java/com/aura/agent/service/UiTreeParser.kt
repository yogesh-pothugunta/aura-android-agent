package com.aura.agent.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.agent.model.ParsedScreen
import com.aura.agent.model.UiNodeInfo
import org.json.JSONArray
import org.json.JSONObject

object UiTreeParser {

    private val SENSITIVE_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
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
            if (node == null || depth > 18 || collected.size >= 75) return

            // Skip our own Aura floating overlay nodes so the AI never clicks itself!
            val nodePkg = node.packageName?.toString().orEmpty()
            if (nodePkg == "com.aura.agent" && pkg != "com.aura.agent") return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val validSize = rect.width() > 14 && rect.height() > 14 && rect.top >= 0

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
                    text = "[REDACTED]"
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

            // Keep only meaningful nodes (dramatically reduces tokens & speeds up Gemini!)
            val hasLabel = text.isNotEmpty() || desc.isNotEmpty()
            val interesting = validSize && (hasLabel || isEditable || (isClickable && viewId.isNotEmpty()))

            if (interesting) {
                collected.add(
                    UiNodeInfo(
                        id = nextId++,
                        text = text.take(70),
                        contentDesc = desc.take(55),
                        viewId = viewId.take(30),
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
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)

        val jsonArr = JSONArray()
        collected.forEach { n ->
            jsonArr.put(JSONObject().apply {
                put("i", n.id)
                if (n.text.isNotEmpty()) put("t", n.text)
                if (n.contentDesc.isNotEmpty() && n.contentDesc != n.text) put("d", n.contentDesc)
                if (n.isEditable) put("e", 1)
                if (n.isClickable) put("k", 1)
                put("xy", "${n.centerX},${n.centerY}")
            })
        }

        val jsonStr = jsonArr.toString()
        val estTokens = (jsonStr.length / 4).coerceAtLeast(20)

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
