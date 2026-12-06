package md.alasdair.cute.localgame

import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheck
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withTestTag
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.anyOf
import org.hamcrest.CoreMatchers.equalTo

/**
 * Only board-square touch targets are exempt: on a phone narrower than 384 dp each square is
 * an eighth of the width, below 48 dp (product owner, #6, decision 1a). All other controls and
 * all other accessibility checks remain checked, including in the production portrait flow.
 */
fun boardAccessibilityValidator(): AccessibilityValidator = AccessibilityValidator()
    .setRunChecksFromRootView(true)
    .setSuppressingResultMatcher(
        allOf(
            matchesCheck(TouchTargetSizeCheck::class.java),
            matchesElements(
                withTestTag(
                    anyOf(
                        ('a'..'h').flatMap { file ->
                            (1..8).map { rank -> equalTo("square-$file$rank") }
                        }
                    )
                )
            )
        )
    )
