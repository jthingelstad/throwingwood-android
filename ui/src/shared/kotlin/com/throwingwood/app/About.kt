package com.throwingwood.app

import androidx.compose.runtime.Composable
import com.throwingwood.pitch.KubbMode

/** A mode is credited to those who may play it: one nobody can see yet is not named. */
fun GameCore.creditsBaseball()=mayStart(KubbMode.BASEBALL)

@Composable internal fun About(g:Game) {
    val tx=LocalPhrases.current
    Version(g)
    if(g.creditsBaseball())Copy(tx("Baseball Kubb was created by Andy Terveer."))
}
