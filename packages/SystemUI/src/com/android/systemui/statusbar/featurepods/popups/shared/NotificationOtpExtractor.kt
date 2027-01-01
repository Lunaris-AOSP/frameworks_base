/*
 * Copyright (C) 2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.featurepods.popups.shared

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle

internal object NotificationOtpExtractor {

    private val OTP_CONTEXT_KEYWORDS =
        Regex(
            """\b(?:otp|one[- ]?time|passcode|verification|verify|verifying|confirm(?:ation)?|security\s+code|auth(?:entication)?|login\s+code|sign[- ]?in|2fa|two[- ]?factor|mfa|pin\s+code|access\s+code|reset\s+code|activation\s+code|validation\s+code|secret\s+code|temp(?:orary)?\s+(?:code|password)|code|pin|token)\b|验证码|認証コード|인증번호|c[óo]digo|codice|код""",
            RegexOption.IGNORE_CASE,
        )

    private val KEYWORD_BEFORE_CODE =
        Regex(
            """(?:otp|code|pin|passcode|token|password|verification|verify|c[óo]digo|codice|код|验证码|認証コード|인증번호)\s*(?:is|[:=\-–—]|for\b[^0-9]{0,20})?\s*(?:[A-Z]-)?(\d{3}[\s\-]\d{3}|\d{4,8})\b""",
            RegexOption.IGNORE_CASE,
        )

    private val CODE_BEFORE_KEYWORD =
        Regex(
            """\b(?:[A-Z]-)?(\d{3}[\s\-]\d{3}|\d{4,8})\b\s+(?:is\s+your|is\s+the|verification|otp|security|login|sign[- ]?in|passcode|code|pin)\b""",
            RegexOption.IGNORE_CASE,
        )

    private val PREFIXED_CODE = Regex("""\b[A-Z]-(\d{4,8})\b""")

    private val STANDALONE_CODE = Regex("""(?<![\d$€£₹¥#@+.:/\-])(\d{4,8})(?![\d.,:/%])""")

    private val DATE_OR_YEAR_PREFIX =
        Regex(
            """(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|in|since|year|©|\(c\))\s*$""",
            RegexOption.IGNORE_CASE,
        )

    private val COPY_OTP_ACTION_LABEL =
        Regex(
            """\bcopy\b.*(?:\botp\b|\bcode\b|\bpin\b|\d{4,8})""",
            RegexOption.IGNORE_CASE,
        )

    fun extract(title: String?, text: String?): String? {
        val combined =
            listOfNotNull(title?.trim()?.takeIf { it.isNotEmpty() }, text?.trim()?.takeIf { it.isNotEmpty() })
                .joinToString("\n")
        if (combined.isEmpty() || !OTP_CONTEXT_KEYWORDS.containsMatchIn(combined)) return null

        KEYWORD_BEFORE_CODE.find(combined)?.groupValues?.getOrNull(1)?.let { raw ->
            normalizeDigits(raw)?.let { return it }
        }
        CODE_BEFORE_KEYWORD.find(combined)?.groupValues?.getOrNull(1)?.let { raw ->
            normalizeDigits(raw)?.let { return it }
        }
        PREFIXED_CODE.find(combined)?.groupValues?.getOrNull(1)?.let { raw ->
            normalizeDigits(raw)?.let { return it }
        }

        for (match in STANDALONE_CODE.findAll(combined)) {
            val candidate = match.groupValues[1]
            if (candidate.length == 4) {
                val asInt = candidate.toIntOrNull()
                if (asInt != null && asInt in 1900..2099) {
                    val prefix = combined.substring(0, match.range.first)
                    if (DATE_OR_YEAR_PREFIX.containsMatchIn(prefix)) continue
                }
            }
            return candidate
        }
        return null
    }

    fun formatForDisplay(code: String): String =
        when (code.length) {
            6 -> "${code.substring(0, 3)} ${code.substring(3)}"
            8 -> "${code.substring(0, 4)} ${code.substring(4)}"
            else -> code
        }

    fun isCopyOtpActionLabel(label: String): Boolean = COPY_OTP_ACTION_LABEL.containsMatchIn(label)

    fun copyToClipboard(context: Context, label: String, code: String): Boolean =
        runCatching {
                val clipboard =
                    context.getSystemService(ClipboardManager::class.java)
                        ?: return@runCatching false
                val clip =
                    ClipData.newPlainText(label, code).apply {
                        description.extras =
                            PersistableBundle().apply {
                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                            }
                    }
                clipboard.setPrimaryClip(clip)
                true
            }
            .getOrDefault(false)

    private fun normalizeDigits(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        return digits.takeIf { it.length in 4..8 }
    }
}
