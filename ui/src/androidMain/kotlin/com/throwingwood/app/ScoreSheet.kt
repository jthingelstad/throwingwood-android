package com.throwingwood.app

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import com.throwingwood.engine.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun ScoreSheet(g:Game) {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    val full=g.sheet.str("text")
    val short=g.sheet.strings("shown").joinToString("\n").ifBlank {full}
    var positions by remember {mutableStateOf(false)}
    Heading(tx("Score sheet"))
    Label("Planet Kubb Notation")
    SelectionContainer {
        Text(if(positions)full else short,Modifier.fillMaxWidth().heightIn(max=380.dp)
            .background(LocalSkin.current.field).border(1.dp,Ink)
            .verticalScroll(rememberScrollState()).padding(9.dp),fontFamily=FontFamily.Monospace,
            fontSize=14.sp,lineHeight=16.sp,color=Ink)
    }
    SwitchRow(tx("Show positions"),positions){positions=it}
    Act(tx("Share score sheet"),id="share-score-sheet",Modifier){ctx.share(full)}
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
        Act(tx("Save"),id="save",Modifier.weight(1f)){save.launch(g.sheet.str("name","game.txt"))}
        Act(tx("Back"),id="back",Modifier.weight(1f),Gold){g.back()}
    }
}
