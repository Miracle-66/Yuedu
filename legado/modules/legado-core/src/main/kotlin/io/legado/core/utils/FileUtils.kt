package io.legado.core.utils

import java.io.File

object FileUtils {
    private val cacheDir = File(System.getProperty("java.io.tmpdir"), "legado_cache").apply { mkdirs() }

    fun getCachePath(): String = cacheDir.absolutePath

    fun getPath(parent: File, vararg names: String): String {
        var file = parent
        for (name in names) {
            file = File(file, name)
        }
        return file.absolutePath
    }

    fun getPath(parentPath: String, vararg names: String): String {
        return getPath(File(parentPath), *names)
    }

    fun createFolderIfNotExist(vararg paths: String): File {
        val file = File(paths.joinToString(File.separator))
        if (!file.exists()) file.mkdirs()
        return file
    }

    fun createFolderIfNotExist(parent: File, vararg names: String): File {
        val file = File(getPath(parent, *names))
        if (!file.exists()) file.mkdirs()
        return file
    }

    fun createFileIfNotExist(parent: File, vararg names: String): File {
        val file = File(getPath(parent, *names))
        file.parentFile?.mkdirs()
        if (!file.exists()) file.createNewFile()
        return file
    }

    fun createFileIfNotExist(filePath: String): File {
        val file = File(filePath)
        file.parentFile?.mkdirs()
        if (!file.exists()) file.createNewFile()
        return file
    }

    fun delete(file: File, recursive: Boolean = true): Boolean {
        return if (recursive && file.isDirectory) {
            file.deleteRecursively()
        } else {
            file.delete()
        }
    }

    fun delete(filePath: String, recursive: Boolean = true): Boolean {
        return delete(File(filePath), recursive)
    }
}

fun File.createFileReplace(): File {
    parentFile?.mkdirs()
    if (exists()) delete()
    createNewFile()
    return this
}
