package dev.ferro.commander

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dev.ferro.commander.core.ErrorCode
import dev.ferro.commander.core.ErrorDetail

internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.str(
    @StringRes id: Int,
    vararg args: Any,
): String = if (args.isEmpty()) activity.getString(id) else activity.getString(id, *args)

internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.plural(
    @PluralsRes id: Int,
    quantity: Int,
    vararg args: Any,
): String = if (args.isEmpty()) {
    activity.resources.getQuantityString(id, quantity, quantity)
} else {
    activity.resources.getQuantityString(id, quantity, *args)
}

internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.errText(
    code: ErrorCode,
    vararg args: Any,
): String = ErrorDetail(code, args.toList()).toUiText().resolve(activity)

internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.num(value: Long): String =
    formatNumber(value, activity.activeLocale())

internal fun Context.str(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) getString(id) else getString(id, *args)

/** Everything that can be read on the screen, for messages about failures. */
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.texts(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
        .flatMap { it.config[SemanticsProperties.Text] }.map { it.text }
