package com.aigame.storage

import java.nio.file.Files
import java.nio.file.Path

/** קבצים בתוך [dir] (במחשב: data/). שם יחסי, כמו "fillers/0.wav". */
class FolderDataFiles(private val dir: Path) : DataFiles {

    override fun exists(name: String): Boolean = Files.exists(dir.resolve(name))

    override fun read(name: String): ByteArray? = dir.resolve(name).takeIf { Files.exists(it) }?.let(Files::readAllBytes)

    override fun write(name: String, bytes: ByteArray) {
        val file = dir.resolve(name)
        Files.createDirectories(file.parent)
        Files.write(file, bytes)
    }
}
