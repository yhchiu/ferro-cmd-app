package dev.ferro.commander

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalContext

@Immutable
sealed interface UiText {
    data class Resource(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText {
        constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())
    }

    data class Plural(@PluralsRes val id: Int, val quantity: Int, val args: List<Any> = emptyList()) : UiText {
        constructor(@PluralsRes id: Int, quantity: Int, vararg args: Any) : this(id, quantity, args.toList())
    }

    data class Dynamic(val value: String) : UiText
}

fun UiText.resolve(context: Context): String = when (this) {
    is UiText.Dynamic -> value
    is UiText.Resource -> {
        if (args.isEmpty()) context.getString(id)
        else {
            val resolved = args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray()
            context.getString(id, *resolved)
        }
    }
    is UiText.Plural -> {
        if (args.isEmpty()) context.resources.getQuantityString(id, quantity, quantity)
        else {
            val resolved = args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray()
            context.resources.getQuantityString(id, quantity, *resolved)
        }
    }
}

@Composable
fun UiText.asString(): String = resolve(LocalContext.current)
