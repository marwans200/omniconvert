package com.omniconvert.app.engine

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ArchiveConverter {

    fun packFiles(files: List<File>, outputFile: File): File {
        val usedNames = hashSetOf<String>()
        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            files.forEachIndexed { idx, file ->
                var name = file.name
                if (!usedNames.add(name)) {
                    name = "${idx + 1}_$name"
                    usedNames.add(name)
                }
                zos.putNextEntry(ZipEntry(name))
                FileInputStream(file).use { fis -> fis.copyTo(zos) }
                zos.closeEntry()
            }
        }
        return outputFile
    }

    fun repackZip(inputZip: File, outputZip: File): File {
        val tempDir = File(outputZip.parentFile, "unzip_${System.currentTimeMillis()}").apply { mkdirs() }
        return try {
            val extracted = mutableListOf<File>()
            ZipInputStream(FileInputStream(inputZip)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val dest = File(tempDir, File(entry.name).name)
                        FileOutputStream(dest).use { fos -> zis.copyTo(fos) }
                        extracted.add(dest)
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            packFiles(extracted, outputZip)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
