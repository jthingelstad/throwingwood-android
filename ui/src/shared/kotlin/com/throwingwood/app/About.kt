package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CreditKind {LEDE,HEADING,TEXT,ITEM}
data class CreditPart(val text:String,val href:String?=null)
class Credit(val kind:CreditKind,vararg val parts:CreditPart) {
    val plain get()=parts.joinToString("") {it.text}
}

/** The version, then the web's credits with their links (AboutCredits.kt). */
@Composable internal fun About(g:Game) {
    val language=LocalPhrases.current.language
    Version(g)
    aboutCredits.getValue(if(language in aboutCredits)language else "en").forEach {credit->
        when(credit.kind) {
            CreditKind.HEADING -> Heading(credit.plain,22,Modifier.padding(top=8.dp).semantics {heading()})
            CreditKind.ITEM -> Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {Copy("•");Linked(credit)}
            else -> Linked(credit)
        }
    }
}

@Composable private fun Linked(credit:Credit) {
    val words=remember(credit) {buildAnnotatedString {
        credit.parts.forEach {part->
            if(part.href==null)append(part.text)
            else withLink(LinkAnnotation.Url(part.href,TextLinkStyles(SpanStyle(fontWeight=FontWeight.Medium,textDecoration=TextDecoration.Underline)))) {append(part.text)}
        }
    }}
    Text(words,fontFamily=Body,fontSize=15.sp,lineHeight=20.sp,color=Ink)
}
