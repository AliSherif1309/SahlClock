package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringParityTest {
    private val placeholderRegex = Regex("""%\d+\$[sd]""")

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes.getNamedItem("name").nodeValue
            map[name] = el.textContent.orEmpty()
        }
        return map
    }

    @Test
    fun englishAndArabicStringsHaveExactParity() {
        val enFile = File("src/main/res/values/strings.xml")
        val arFile = File("src/main/res/values-ar/strings.xml")
        assertTrue("Missing EN strings.xml at ${enFile.absolutePath}", enFile.exists())
        assertTrue("Missing AR strings.xml at ${arFile.absolutePath}", arFile.exists())

        val en = parseStrings(enFile)
        val ar = parseStrings(arFile)

        val missingInAr = en.keys - ar.keys
        val extraInAr = ar.keys - en.keys
        assertTrue("Keys missing in values-ar/strings.xml: $missingInAr", missingInAr.isEmpty())
        assertTrue("Extra keys in values-ar/strings.xml: $extraInAr", extraInAr.isEmpty())

        en.forEach { (key, enVal) ->
            val arVal = ar[key].orEmpty()
            assertFalse("Empty EN value for $key", enVal.isBlank())
            assertFalse("Empty AR value for $key", arVal.isBlank())
            val enPh = placeholderRegex.findAll(enVal).map { it.value }.sorted().toList()
            val arPh = placeholderRegex.findAll(arVal).map { it.value }.sorted().toList()
            assertEquals("Format placeholder mismatch for key '$key'", enPh, arPh)
        }
    }
}
