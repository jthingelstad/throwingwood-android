package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONObject

/** The player card: a name the game makes and one of the faces, by mouse, keys or controller.
 *  A city set on the web or a phone is kept. A new player comes here right after signing in. */
@Composable internal fun EditCard(g:Game) {
    val tx=LocalPhrases.current
    var name by remember { mutableStateOf(g.name) }
    var face by remember { mutableStateOf(g.face) }
    val faces=remember {
        avatarChoices(JSONObject(checkNotNull(Game::class.java.getResourceAsStream("/Art/manifest.json"))
            .bufferedReader().use { it.readText() }).items("avatars"))
    }
    Heading(tx("Player card"))
    Row(Modifier.fillMaxWidth(),gap,androidx.compose.ui.Alignment.CenterVertically) {
        Art("Art/avatars/$face-256.png",Modifier.size(52.dp))
        Strong(name,Modifier.weight(1f),20)
    }
    Act(tx("Roll another name"),enabled=!g.busy) { name=g.randomName() }
    for(row in faces.chunked(7)) Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp)) {
        for(f in row) {
            val id=f.str("id")
            Art("Art/avatars/$id-256.png",Modifier.weight(1f).aspectRatio(1f).outline(if(face==id)Gold else Paper)
                .woodClick { face=id }.semantics { selected=face==id }.padding(4.dp),
                listOfNotNull(g.sceneName(f.str("scene")),f.str("piece"),f.optString("team").ifEmpty { null }).joinToString(" "))
        }
        repeat(7-row.size) { Spacer(Modifier.weight(1f)) }
    }
    Act(tx("Save card"),color=Gold,enabled=!g.busy) { g.saveCard(name,face) }
    Quiet(tx("Back")) { g.back() }
}

fun Game.saveCard(name:String,face:String) {
    val city=card.optJSONObject("city") ?: JSONObject.NULL
    runTask {
        val saved=try { api.send("account/card","PUT",obj("name" to name,"king" to face,"city" to city)).getJSONObject("account") }
            catch(e:Refusal) { toast=AccountWords.of(e) ?: FAILED;return@runTask }
        val go=afterCard
        cardSaved(saved)
        if(page==Page.EDIT)back()
        go?.invoke()
    }
}
