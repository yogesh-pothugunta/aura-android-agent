package com.aura.agent.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.agent.model.ParsedScreen
import com.aura.agent.model.UiNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Two-pass priority UI Tree parser inspired by DroidRun / Mobile-Agent-v3:
 * Pass 1: Collects ALL editable fields, clickable action buttons, search icons, and scrollable containers
 *         so critical controls are NEVER truncated on dense tablet screens (e.g., YouTube/Swiggy).
 * Pass 2: Fills remaining budget with meaningful visible text labels (titles, ratings, prices).
 */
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

    private const val MAX_TOTAL_NODES = 115

    fun parse(root: AccessibilityNodeInfo?, privacyShield: Boolean): ParsedScreen {
        val startMs = System.currentTimeMillis()
        val pkg = root?.packageName?.toString().orEmpty()

        if (root == null) {
            return ParsedScreen(pkg, emptyList(), "[]", 0, false, System.currentTimeMillis() - startMs, 10)
        }

        if (privacyShield && SENSITIVE_PACKAGES.contains(pkg)) {
            return ParsedScreen(pkg, emptyList(), "[]", 1, true, System.currentTimeMillis() - startMs, 12)
        }

        val priorityInteractive = mutableListOf<UiNodeInfo>()
        val secondaryText = mutableListOf<UiNodeInfo>()
        val seenKeys = HashSet<String>()
        var redactedCount = 0

        fun shortClass(full: String): String = when {
            full.contains("EditText") -> "Input"
            full.contains("Button") -> "Btn"
            full.contains("ImageView") || full.contains("ImageButton") -> "Icon"
            full.contains("Switch") || full.contains("Toggle") || full.contains("CheckBox") -> "Switch"
            full.contains("RecyclerView") || full.contains("ScrollView") -> "List"
            full.contains("TextView") -> "Txt"
            else -> full.substringAfterLast(".").take(10)
        }

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24 || !node.isVisibleToUser) return

            val nodePkg = node.packageName?.toString().orEmpty()
            if (nodePkg == "com.aura.agent" && pkg != "com.aura.agent") return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val validSize = rect.width() >= 18 && rect.height() >= 18 && rect.left >= -10 && rect.top >= 0

            if (validSize) {
                var text = node.text?.toString()?.trim().orEmpty()
                var desc = node.contentDescription?.toString()?.trim().orEmpty()
                val viewId = node.viewIdResourceName?.substringAfterLast("/").orEmpty()
                val cls = node.className?.toString().orEmpty()
                val isPassword = node.isPassword
                val isClickable = node.isClickable
                val isEditable = node.isEditable
                val isScrollable = node.isScrollable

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

                val hasLabel = text.isNotEmpty() || desc.isNotEmpty()
                val isSearchish = text.contains("search", true) || desc.contains("search", true) ||
                    viewId.contains("search", true) || desc.contains("play", true) ||
                    desc.contains("navigate up", true) || desc.contains("back", true) ||
                    desc.contains("cart", true) || desc.contains("add", true)

                val dedupKey = "${rect.centerX() / 20}:${rect.centerY() / 20}:${text.take(24)}:${desc.take(24)}"

                if (!seenKeys.contains(dedupKey)) {
                    val info = UiNodeInfo(
                        id = 0, // Assigned cleanly after merging passes
                        text = text.take(80),
                        contentDesc = desc.take(65),
                        viewId = viewId.take(28),
                        className = shortClass(cls),
                        bounds = Rect(rect),
                        isClickable = isClickable,
                        isScrollable = isScrollable,
                        isEditable = isEditable,
                        isPassword = isPassword
                    )

                    when {
                        isEditable || isSearchish || (isClickable && hasLabel) || (isClickable && viewId.isNotEmpty()) -> {
                            seenKeys.add(dedupKey)
                            priorityInteractive.add(info)
                        }
                        hasLabel -> {
                            seenKeys.add(dedupKey)
                            secondaryText.add(info)
                        }
                    }
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)

        // Prioritize top toolbar & interactive buttons first, then visible labels
        val merged = (priorityInteractive.take(85) + secondaryText.take(MAX_TOTAL_NODES - priorityInteractive.take(85).size))
            .mapIndexed { index, node -> node.copy(id = index + 1) }

        val jsonArr = JSONArray()
        merged.forEach { n ->
            jsonArr.put(JSONObject().apply {
                put("i", n.id)
                put("c", n.className)
                if (n.text.isNotEmpty()) put("t", n.text)
                if (n.contentDesc.isNotEmpty() && n.contentDesc != n.text) put("d", n.contentDesc)
                if (n.viewId.isNotEmpty()) put("v", n.viewId)
                val flags = buildString {
                    if (n.isClickable) append("K")
                    if (n.isEditable) append("E")
                    if (n.isScrollable) append("S")
                    if (n.isPassword) append("P")
                }
                if (flags.isNotEmpty()) put("f", flags)
                put("xy", "${n.centerX},${n.centerY}")
            })
        }

        val jsonStr = jsonArr.toString()
        val estTokens = (jsonStr.length / 4).coerceAtLeast(20)

        return ParsedScreen(
            packageName = pkg,
            nodes = merged,
            compactJson = jsonStr,
            redactedCount = redactedCount,
            isBlockedSensitiveApp = false,
            parseTimeMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            estimatedTokens = estTokens
        )
    }

    /**
     * Generates a lightweight screen signature to verify whether an action actually changed the UI.
     */
    fun fingerprint(screen: ParsedScreen): String {
        val sample = screen.nodes.take(18).joinToString("|") { "${it.text}:${it.contentDesc}" }
        return "${screen.packageName}#${screen.nodes.size}#${sample.hashCode()}"
    }

    fun isSensitivePaymentOrCheckout(label: String): Boolean {
        val lower = label.lowercase()
        return SENSITIVE_ACTION_WORDS.any { lower.contains(it) }
    }
}
