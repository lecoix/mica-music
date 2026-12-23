package com.mica.music.data

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.mica.music.util.UiText

/** 一次性用户提示（Snackbar 等），[id] 用于 LaunchedEffect 去重。 */
data class UserMessage(
    val uiText: UiText,
    val id: Long = System.nanoTime(),
    val isError: Boolean = false,
) {
    constructor(
        text: String,
        id: Long = System.nanoTime(),
        isError: Boolean = false,
    ) : this(
        uiText = UiText.DynamicString(text),
        id = id,
        isError = isError,
    )

    /** 兼容既有读取点；本地化资源消息请优先使用 [resolve]。 */
    val text: String
        get() = when (uiText) {
            is UiText.DynamicString -> uiText.value
            is UiText.StringResource -> uiText.toString()
            is UiText.PluralResource -> uiText.toString()
        }

    fun resolve(context: Context): String = uiText.asString(context)

    companion object {
        fun res(
            @StringRes resId: Int,
            vararg args: Any,
            id: Long = System.nanoTime(),
        ): UserMessage = UserMessage(
            uiText = UiText.res(resId, *args),
            id = id,
        )

        fun plural(
            @PluralsRes resId: Int,
            quantity: Int,
            vararg args: Any,
            id: Long = System.nanoTime(),
        ): UserMessage = UserMessage(
            uiText = UiText.plural(resId, quantity, *args),
            id = id,
        )
    }
}
