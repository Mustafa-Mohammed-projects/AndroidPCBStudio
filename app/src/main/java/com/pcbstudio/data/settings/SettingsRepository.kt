package com.pcbstudio.data.settings

import android.content.Context
import com.pcbstudio.engine.render2d.BoardColor
import com.pcbstudio.engine.render2d.Finish
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the schematic sheet is coloured. */
enum class SheetTheme { AUTO, PAPER, DARK }

/** User preferences. Defaults: green board, gold finish, schematic follows the system theme. */
data class AppSettings(
    val boardColor: BoardColor = BoardColor.GREEN,
    val finish: Finish = Finish.GOLD,
    val sheet: SheetTheme = SheetTheme.AUTO,
    val showGrid: Boolean = true,
)

/** Preferences persisted in SharedPreferences; exposes the current value as a flow. */
@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = mutable.asStateFlow()

    private inline fun <reified E : Enum<E>> enumOf(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, null) ?: return default) }.getOrDefault(default)

    private fun read() = AppSettings(
        enumOf("boardColor", BoardColor.GREEN), enumOf("finish", Finish.GOLD),
        enumOf("sheet", SheetTheme.AUTO), prefs.getBoolean("showGrid", true),
    )

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(mutable.value)
        prefs.edit()
            .putString("boardColor", next.boardColor.name).putString("finish", next.finish.name)
            .putString("sheet", next.sheet.name).putBoolean("showGrid", next.showGrid).apply()
        mutable.value = next
    }
}
