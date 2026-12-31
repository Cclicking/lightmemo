package com.click.lightmemo.ui.components

import androidx.compose.ui.graphics.vector.ImageVector

internal object AppIcons {
    val stats: ImageVector get() = AppSymbols.Years
    val assistant: ImageVector get() = AppSymbols.MessagesFill
    val recommend: ImageVector get() = AppSymbols.Album
    val settings: ImageVector get() = AppSymbols.Settings

    fun today(dayOfMonth: Int): ImageVector = todayIcons[dayOfMonth - 1]

    private val todayIcons: List<ImageVector> = listOf(
        AppSymbols.Th1,
        AppSymbols.Th2,
        AppSymbols.Th3,
        AppSymbols.Th4,
        AppSymbols.Th5,
        AppSymbols.Th6,
        AppSymbols.Th7,
        AppSymbols.Th8,
        AppSymbols.Th9,
        AppSymbols.Th10,
        AppSymbols.Th11,
        AppSymbols.Th12,
        AppSymbols.Th13,
        AppSymbols.Th14,
        AppSymbols.Th15,
        AppSymbols.Th16,
        AppSymbols.Th17,
        AppSymbols.Th18,
        AppSymbols.Th19,
        AppSymbols.Th20,
        AppSymbols.Th21,
        AppSymbols.Th22,
        AppSymbols.Th23,
        AppSymbols.Th24,
        AppSymbols.Th25,
        AppSymbols.Th26,
        AppSymbols.Th27,
        AppSymbols.Th28,
        AppSymbols.Th29,
        AppSymbols.Th30,
        AppSymbols.Th31,
    )
}
