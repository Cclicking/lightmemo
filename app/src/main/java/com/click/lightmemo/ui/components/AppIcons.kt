package com.click.lightmemo.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Album
import top.yukonga.miuix.kmp.icon.extended.Th1
import top.yukonga.miuix.kmp.icon.extended.Th10
import top.yukonga.miuix.kmp.icon.extended.Th11
import top.yukonga.miuix.kmp.icon.extended.Th12
import top.yukonga.miuix.kmp.icon.extended.Th13
import top.yukonga.miuix.kmp.icon.extended.Th14
import top.yukonga.miuix.kmp.icon.extended.Th15
import top.yukonga.miuix.kmp.icon.extended.Th16
import top.yukonga.miuix.kmp.icon.extended.Th17
import top.yukonga.miuix.kmp.icon.extended.Th18
import top.yukonga.miuix.kmp.icon.extended.Th19
import top.yukonga.miuix.kmp.icon.extended.Th2
import top.yukonga.miuix.kmp.icon.extended.Th20
import top.yukonga.miuix.kmp.icon.extended.Th21
import top.yukonga.miuix.kmp.icon.extended.Th22
import top.yukonga.miuix.kmp.icon.extended.Th23
import top.yukonga.miuix.kmp.icon.extended.Th24
import top.yukonga.miuix.kmp.icon.extended.Th25
import top.yukonga.miuix.kmp.icon.extended.Th26
import top.yukonga.miuix.kmp.icon.extended.Th27
import top.yukonga.miuix.kmp.icon.extended.Th28
import top.yukonga.miuix.kmp.icon.extended.Th29
import top.yukonga.miuix.kmp.icon.extended.Th3
import top.yukonga.miuix.kmp.icon.extended.Th30
import top.yukonga.miuix.kmp.icon.extended.Th31
import top.yukonga.miuix.kmp.icon.extended.Th4
import top.yukonga.miuix.kmp.icon.extended.Th5
import top.yukonga.miuix.kmp.icon.extended.Th6
import top.yukonga.miuix.kmp.icon.extended.Th7
import top.yukonga.miuix.kmp.icon.extended.Th8
import top.yukonga.miuix.kmp.icon.extended.Th9
import top.yukonga.miuix.kmp.icon.extended.Years
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Messages

internal object AppIcons {
    val stats: ImageVector get() = MiuixIcons.Years
    val assistant: ImageVector get() = MiuixIcons.Messages
    val recommend: ImageVector get() = MiuixIcons.Album
    val settings: ImageVector get() = MiuixIcons.Settings

    fun today(dayOfMonth: Int): ImageVector = todayIcons[dayOfMonth - 1]

    private val todayIcons: List<ImageVector> = listOf(
        MiuixIcons.Th1,
        MiuixIcons.Th2,
        MiuixIcons.Th3,
        MiuixIcons.Th4,
        MiuixIcons.Th5,
        MiuixIcons.Th6,
        MiuixIcons.Th7,
        MiuixIcons.Th8,
        MiuixIcons.Th9,
        MiuixIcons.Th10,
        MiuixIcons.Th11,
        MiuixIcons.Th12,
        MiuixIcons.Th13,
        MiuixIcons.Th14,
        MiuixIcons.Th15,
        MiuixIcons.Th16,
        MiuixIcons.Th17,
        MiuixIcons.Th18,
        MiuixIcons.Th19,
        MiuixIcons.Th20,
        MiuixIcons.Th21,
        MiuixIcons.Th22,
        MiuixIcons.Th23,
        MiuixIcons.Th24,
        MiuixIcons.Th25,
        MiuixIcons.Th26,
        MiuixIcons.Th27,
        MiuixIcons.Th28,
        MiuixIcons.Th29,
        MiuixIcons.Th30,
        MiuixIcons.Th31,
    )
}
