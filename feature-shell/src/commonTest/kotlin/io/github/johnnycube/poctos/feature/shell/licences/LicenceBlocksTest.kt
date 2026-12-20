package io.github.johnnycube.poctos.feature.shell.licences

import kotlin.test.Test
import kotlin.test.assertEquals

class LicenceBlocksTest {
    @Test
    fun aWrappedParagraphBecomesOneParagraph() {
        val blocks = LicenceBlocks.of(
            "Permission is hereby granted, free of charge, to any person obtaining a copy of\nthis software and associated documentation files, to deal in the Software.\n",
        )
        assertEquals(
            listOf(
                LicenceBlock(
                    "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files, to deal in the Software.",
                    false,
                ),
            ),
            blocks,
        )
    }

    @Test
    fun blankLinesSeparateParagraphsAndCrLfIsLf() {
        val blocks = LicenceBlocks.of(
            "First paragraph that is long enough to be running text, wrapped\r\nonto a second line of the file.\r\n\r\n\r\nSecond one is a single line.\r\n",
        )
        assertEquals(2, blocks.size)
        assertEquals("First paragraph that is long enough to be running text, wrapped onto a second line of the file.", blocks[0].text)
        assertEquals("Second one is a single line.", blocks[1].text)
    }

    @Test
    fun aRuleAndATableKeepTheirLines() {
        val title = LicenceBlocks.of("Mozilla Public License Version 2.0\n==================================\n").single()
        assertEquals(LicenceBlock("Mozilla Public License Version 2.0\n==================================", true), title)
        val table = LicenceBlocks.of(
            "  Set                     Licence   Text\n  Powerline Symbols       MIT       PowerlineSymbols-MIT.txt\n",
        ).single()
        assertEquals(true, table.keepsLines)
        assertEquals("Set                     Licence   Text\nPowerline Symbols       MIT       PowerlineSymbols-MIT.txt", table.text)
    }

    @Test
    fun shortLinesStayLines() {
        val block = LicenceBlocks.of("Copyright (c) 2025, ZETETIC LLC\nAll rights reserved.\n").single()
        assertEquals(LicenceBlock("Copyright (c) 2025, ZETETIC LLC\nAll rights reserved.", true), block)
    }

    @Test
    fun twoSpacesAfterASentenceAreNotAColumn() {
        val block = LicenceBlocks.of(
            "This is the end of a sentence.  Another sentence follows it in the same wrapped\nparagraph of the licence text.\n",
        ).single()
        assertEquals(false, block.keepsLines)
    }

    @Test
    fun indentedContinuationLinesAreJoined() {
        val block = LicenceBlocks.of(
            "1.1. \"Contributor\"\n    means each individual or legal entity that creates, contributes to\n    the creation of, or owns Covered Software.\n",
        )
        assertEquals(1, block.size)
        assertEquals(
            "1.1. \"Contributor\" means each individual or legal entity that creates, contributes to the creation of, or owns Covered Software.",
            block.single().text,
        )
    }
}
