package com.throwingwood.app

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.throwingwood.engine.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun ScoreSheet(g:Game) {
    val ctx=LocalContext.current
    SheetBody(g.sheet) {
        Act(LocalPhrases.current("Share"),"share-score-sheet",Modifier) {ctx.share(g.sheet.str("text"))}
    }
}

@Composable internal fun SheetActions(g:Game) {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    val full=g.sheet.str("text")
    var copied by remember {mutableStateOf(false)}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri->
        if(uri!=null)g.runTask {
            withContext(Dispatchers.IO) {
                val stream=checkNotNull(ctx.contentResolver.openOutputStream(uri))
                stream.bufferedWriter().use {it.write(full)}
            }
            g.toast=tx("Score sheet saved")
        }
    }
    Line {
        Act(if(copied)tx("Copied") else tx("Copy"),"copy",Modifier.weight(1.2f)){
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(tx("Score sheet"),full))
            copied=true
        }
        Act(tx("DOWNLOAD"),id="save",Modifier.weight(1.3f)){save.launch(g.sheet.str("name","game.txt"))}
        Act(tx("Back"),id="back",Modifier.weight(1f),Gold){g.back()}
    }
}
