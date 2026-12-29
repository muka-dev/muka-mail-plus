/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Attachment
import de.mko.mail.core.CloudFile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(CloudState())
    private val tree = mapOf(
        "/" to listOf(CloudFile("/Kunden", isFolder = true), CloudFile("/note.txt", isFolder = false)),
        "/Kunden" to emptyList(),
    )

    @Test
    fun offersNextcloudAsTheTargetOfAnAttachment() {
        val report = Attachment("2", "report.pdf")
        var chosen: Attachment? = null
        compose.setContent {
            AppTheme { AttachmentList(listOf(report), { false }, onOpen = {}, onSave = { _, _ -> }, onSaveToCloud = { chosen = it }) }
        }

        compose.onNodeWithContentDescription(text(R.string.save_attachment, "report.pdf")).performClick()
        compose.onNodeWithText(text(R.string.save_to_cloud)).performClick()

        assertEquals(report, chosen)
    }

    @Test
    fun picksTheFolderThatIsOpen() {
        var picked: String? = null
        compose.setContent {
            AppTheme {
                FolderPicker(state, onOpen = { state = CloudState(it, tree.getValue(it)) }, onPick = { picked = it }, onDismiss = {})
            }
        }
        compose.onNodeWithText("note.txt").assertDoesNotExist()

        compose.onNodeWithText("Kunden").performClick()
        compose.onNodeWithText(text(R.string.no_folders)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.save_here)).performClick()
        assertEquals("/Kunden", picked)

        compose.onNodeWithText(text(R.string.parent_folder)).performClick()
        compose.onNodeWithText("Kunden").assertIsDisplayed()
    }

    @Test
    fun picksAFileToAttach() {
        var picked: String? = null
        compose.setContent {
            AppTheme {
                FilePicker(state, onOpen = { state = CloudState(it, tree.getValue(it)) }, onPick = { picked = it }, onDismiss = {})
            }
        }

        compose.onNodeWithText("note.txt").performClick()

        assertEquals("/note.txt", picked)
    }

    @Test
    fun cannotSaveIntoAFolderThatDidNotLoad() {
        state = CloudState("/gone", failed = true)
        compose.setContent { AppTheme { FolderPicker(state, onOpen = {}, onPick = {}, onDismiss = {}) } }

        compose.onNodeWithText(text(R.string.error_cloud_list)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.save_here)).assertIsNotEnabled()
    }

    private fun text(id: Int, vararg arguments: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *arguments)
}
