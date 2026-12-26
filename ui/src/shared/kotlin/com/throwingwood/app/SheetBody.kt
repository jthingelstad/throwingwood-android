package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import org.json.JSONObject

private const val NOTATION_URL="https://thingelstad.xyz/things/planet-kubb-score/?ref=kubb-sheet"

/** The match so far as a Planet Kubb Notation file (the web's src/ui/sheet.ts): without its positions until they
 *  are asked for. [sheet] is the engine's; [more] stands before SHOW POSITIONS. */
@Composable internal fun SheetBody(sheet:JSONObject,more:@Composable RowScope.()->Unit={}) {
    val tx=LocalPhrases.current
    val links=LocalUriHandler.current
    val full=sheet.str("text")
    val short=remember(sheet) {sheet.strings("shown").joinToString("\n").ifBlank {full}}
    var positions by remember {mutableStateOf(false)}
    Column {
        Heading(tx("Score sheet"))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.Center) {
            Copy(tx(if(sheet.optBoolean("done"))"The whole match." else "The match so far."),Modifier.align(Alignment.CenterVertically),size=14)
            Box(Modifier.heightIn(min=48.dp).press(id="sheet-how") {runCatching {links.openUri(NOTATION_URL)}},Alignment.Center) {
                Text(tx("How to read it"),fontFamily=Body,fontSize=14.sp,fontWeight=FontWeight.Medium,color=Ink,textDecoration=TextDecoration.Underline)
            }
        }
    }
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp,Alignment.End),Alignment.CenterVertically) {
        more()
        Act(tx(if(positions)"HIDE POSITIONS" else "SHOW POSITIONS"),"sheet-positions",Modifier) {positions=!positions}
    }
    val corner=RoundedCornerShape(6.dp)
    SelectionContainer {
        Text(if(positions)full else short,Modifier.fillMaxWidth().heightIn(max=380.dp).clip(corner)
            .background(LocalSkin.current.field).border(3.dp,Ink,corner)
            .verticalScroll(rememberScrollState()).padding(11.dp,9.dp),fontFamily=FontFamily.Monospace,
            fontSize=14.sp,lineHeight=20.sp,color=Ink)
    }
}
