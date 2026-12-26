package com.throwingwood.app

import androidx.compose.runtime.Composable

/** The Settings row and the page's title for the open-source licences the package carries. */
const val NOTICES="Open-source licenses"

/**
 * The notices as a plain list of paragraphs: third-party-notices.txt (ThirdPartyNotices in
 * buildSrc writes it into every package), split at blank lines, its `== Title ==` rules as
 * titles. Null text: the notices are not in this build (a development run of the desktop).
 */
fun noticeParagraphs(text:String):List<String> =
    text.replace("\r\n","\n").split(Regex("\n\\s*\n")).map { it.trimEnd() }.filter { it.isNotBlank() }

/** A paragraph that is one of the file's section rules, as its title. */
fun noticeTitle(paragraph:String):String? =
    Regex("^== (.+?) =+$").matchEntire(paragraph.trim())?.groupValues?.get(1)

@Composable fun NoticeList(text:String?) {
    val tx=LocalPhrases.current
    if(text==null) { Copy(tx("The licenses are in the packaged game, beside its launcher."),color=Muted); return }
    for(p in noticeParagraphs(text)) {
        val title=noticeTitle(p)
        if(title!=null) Title(title) else Copy(p,size=13)
    }
}
