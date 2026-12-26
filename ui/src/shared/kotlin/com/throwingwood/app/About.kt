package com.throwingwood.app

import androidx.compose.runtime.Composable

@Composable internal fun About(g:Game) {
    val tx=LocalPhrases.current
    Version(g)
    Copy(tx("Baseball Kubb was created by Andy Terveer."))
}
