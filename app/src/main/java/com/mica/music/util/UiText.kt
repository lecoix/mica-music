package com.mica.music.util

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * 与 UI 层解耦的本地化文本模型：
 * - 非 UI 层（data / playback / actions / audiofx / media）只持有资源 ID 与参数，不依赖 Compose 或 Activity Context；
 * - UI / 通知 / 小组件层通过 [asString] 在展示时刻按当前系统或应用语言解析。
 */
sealed interface UiText {

    data class DynamicString(val value: String) : UiText

    data class StringResource(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiText

    data class PluralResource(
        @param:PluralsRes val resId: Int,
        val quantity: Int,
        val args: List<Any> = emptyList(),
    ) : UiText

    fun asString(context: Context): String = when (this) {
        is DynamicString -> value
        is StringResource -> {
            if (args.isEmpty()) {
                context.getString(resId)
            } else {
                val resolved = Array(args.size) { index -> resolveArg(args[index], context) }
                context.getString(resId, *resolved)
            }
        }
        is PluralResource -> {
            if (args.isEmpty()) {
                context.resources.getQuantityString(resId, quantity)
            } else {
                val resolved = Array(args.size) { index -> resolveArg(args[index], context) }
                context.resources.getQuantityString(resId, quantity, *resolved)
            }
        }
    }

    @Composable
    fun asString(): String = when (this) {
        is DynamicString -> value
        is StringResource -> {
            if (args.isEmpty()) {
                stringResource(resId)
            } else {
                val resolved = Array(args.size) { index -> resolveArgComposable(args[index]) }
                stringResource(resId, *resolved)
            }
        }
        is PluralResource -> {
            if (args.isEmpty()) {
                pluralStringResource(resId, quantity)
            } else {
                val resolved = Array(args.size) { index -> resolveArgComposable(args[index]) }
                pluralStringResource(resId, quantity, *resolved)
            }
        }
    }

    companion object {
        fun dynamic(value: String): UiText = DynamicString(value)

        fun res(@StringRes resId: Int, vararg args: Any): UiText =
            StringResource(resId = resId, args = args.toList())

        fun plural(@PluralsRes resId: Int, quantity: Int, vararg args: Any): UiText =
            PluralResource(resId = resId, quantity = quantity, args = args.toList())

        private fun resolveArg(arg: Any, context: Context): Any =
            if (arg is UiText) arg.asString(context) else arg

        @Composable
        private fun resolveArgComposable(arg: Any): Any =
            if (arg is UiText) arg.asString() else arg
    }
}
