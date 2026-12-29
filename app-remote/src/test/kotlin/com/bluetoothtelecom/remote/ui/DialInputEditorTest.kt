package com.bluetoothtelecom.remote.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class DialInputEditorTest {

    @Test
    fun `insertAtCursor inserts digit in the middle and advances cursor`() {
        val initial = TextFieldValue("091234567", TextRange(2))
        val updated = DialInputEditor.insertAtCursor(initial, "0")
        assertEquals("0901234567", updated.text)
        assertEquals(TextRange(3), updated.selection)
    }

    @Test
    fun `insertAtCursor replaces selected text`() {
        val initial = TextFieldValue("090-123-4567", TextRange(3, 4))
        val updated = DialInputEditor.insertAtCursor(initial, "9")
        assertEquals("0909123-4567", updated.text)
        assertEquals(TextRange(4), updated.selection)
    }

    @Test
    fun `backspaceAtCursor deletes before cursor or deletes selected range`() {
        val middle = TextFieldValue("0901234", TextRange(3))
        val afterMiddle = DialInputEditor.backspaceAtCursor(middle)
        assertEquals("091234", afterMiddle.text)
        assertEquals(TextRange(2), afterMiddle.selection)

        val selected = TextFieldValue("0901234", TextRange(1, 4))
        val afterSelected = DialInputEditor.backspaceAtCursor(selected)
        assertEquals("0234", afterSelected.text)
        assertEquals(TextRange(1), afterSelected.selection)

        val atStart = TextFieldValue("090", TextRange(0))
        assertEquals(atStart, DialInputEditor.backspaceAtCursor(atStart))
    }
}
