package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.throwingwood.pitch.Gifts
import com.throwingwood.engine.*
import androidx.compose.material3.Text

/** The gift card (web 3.2 src/ui/look/gift.jsx; the gift screen canvas Jamie approved): the
 *  gifts of chips and emotes the api gave since the player last looked, once over the home.
 *  Its paper ([GiftPaper]) over the screen dimmed with ink. Either button, back, or a tap on the dim marks them seen. */
@Composable fun GiftCard(g:Game,view:Gifts.View) {
    val skin=LocalSkin.current
    Dialog({ g.giftChosen(view,null) },DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        // the card draws its own dim: ink at 45%, not the window's grey
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        CompositionLocalProvider(LocalSkin provides skin) {
        Box(Modifier.fillMaxSize().background(skin.ink.copy(alpha=.45f))
            .clickable(remember { MutableInteractionSource() },null) { g.giftChosen(view,null) }
            .safeDrawingPadding().padding(16.dp),Alignment.Center) {
            GiftPaper(g,view,Modifier.clickable(remember { MutableInteractionSource() },null) {})
        }
        }
    }
}
