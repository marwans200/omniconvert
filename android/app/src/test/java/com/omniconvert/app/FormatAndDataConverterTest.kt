package com.omniconvert.app

import com.omniconvert.app.engine.ArchiveConverter
import com.omniconvert.app.engine.FileCategory
import com.omniconvert.app.engine.FormatRegistry
import com.omniconvert.app.engine.ImagePdfDataConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FormatAndDataConverterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun registryMapsVideoAudioImageAndDataTargets() {
        val mkvTargets = FormatRegistry.targetsFor("mkv")
        assertTrue(mkvTargets.contains("mp4"))
        assertTrue(mkvTargets.contains("mp3"))
        assertTrue(mkvTargets.contains("wav"))

        val pngTargets = FormatRegistry.targetsFor("png")
        assertTrue(pngTargets.contains("jpg"))
        assertTrue(pngTargets.contains("webp"))
        assertTrue(pngTargets.contains("pdf"))

        assertEquals(FileCategory.AUDIO, FormatRegistry.categoryOf("wav"))
    }

    @Test
    fun structuredDataConvertsBetweenJsonYamlCsvAndXml() {
        val jsonFile = tmp.newFile("sample.json")
        jsonFile.writeText("""[{"name":"Alice","role":"Admin"},{"name":"Bob","role":"User"}]""")

        val yamlFile = File(tmp.root, "sample.yaml")
        ImagePdfDataConverter.convertDataOrDoc(jsonFile, yamlFile, "json", "yaml")
        assertTrue(yamlFile.readText().contains("Alice"))

        val csvFile = File(tmp.root, "sample.csv")
        ImagePdfDataConverter.convertDataOrDoc(yamlFile, csvFile, "yaml", "csv")
        val csvText = csvFile.readText()
        assertTrue(csvText.contains("name") && csvText.contains("role"))
        assertTrue(csvText.contains("Bob") && csvText.contains("User"))

        val xmlFile = File(tmp.root, "sample.xml")
        ImagePdfDataConverter.convertDataOrDoc(csvFile, xmlFile, "csv", "xml")
        assertTrue(xmlFile.readText().contains("<root>"))
    }

    @Test
    fun archiveConverterPacksAndRepacksZip() {
        val a = tmp.newFile("a.txt").apply { writeText("hello") }
        val b = tmp.newFile("b.txt").apply { writeText("world") }
        val zip1 = File(tmp.root, "one.zip")
        ArchiveConverter.packFiles(listOf(a, b), zip1)
        assertTrue(zip1.length() > 0)

        val zip2 = File(tmp.root, "two.zip")
        ArchiveConverter.repackZip(zip1, zip2)
        assertTrue(zip2.length() > 0)
    }
}
