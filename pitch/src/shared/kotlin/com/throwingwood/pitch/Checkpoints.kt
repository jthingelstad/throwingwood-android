package com.throwingwood.pitch

import java.io.File
import org.json.JSONObject

class Checkpoints(root: File, name: String = "backyard") {
    private val file = File(root,name)
    val exists get() = file.isFile
    fun read() = JSONObject(readAtomic(file).decodeToString())
    fun save(game: JSONObject) = writeAtomic(file, game.toString().encodeToByteArray())
    fun clear() = deleteAtomic(file)
}
