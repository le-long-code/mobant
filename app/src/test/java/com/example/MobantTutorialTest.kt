package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.data.local.MobantDatabase
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantTutorialTest {

    @Test
    fun `miniAppRegistry includes tutorials mini-app`() {
        val ids = MiniAppRegistry.registeredMiniApps.map { it.id }
        assertTrue(ids.contains(MiniAppId.TUTORIALS))
    }

    @Test
    fun `tutorialRepository creates project attaches workspace steps reorders and deletes`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.createProject("AI Studio Prompt Flow", "Google AI Studio")
        assertTrue(project.id > 0)
        assertEquals("AI Studio Prompt Flow", project.title)

        val img1 = storage.createTargetFile(WorkspaceStorageEngine.FOLDER_CAPTURES, "step_one.jpg")
        img1.writeBytes(byteArrayOf(1, 2, 3))
        val art1Id = db.artifactDao().insert(
            WorkspaceArtifactEntity(
                name = img1.name,
                folderName = WorkspaceStorageEngine.FOLDER_CAPTURES,
                relativePath = storage.relativePathFor(img1),
                kind = ArtifactKind.PHOTO.name,
                mimeType = "image/jpeg",
                sizeBytes = img1.length(),
                sourceMiniApp = "CAMERA",
            ),
        )
        val art1 = db.artifactDao().getById(art1Id)!!

        val img2 = storage.createTargetFile(WorkspaceStorageEngine.FOLDER_CAPTURES, "step_two.jpg")
        img2.writeBytes(byteArrayOf(4, 5, 6))
        val art2Id = db.artifactDao().insert(
            WorkspaceArtifactEntity(
                name = img2.name,
                folderName = WorkspaceStorageEngine.FOLDER_CAPTURES,
                relativePath = storage.relativePathFor(img2),
                kind = ArtifactKind.PHOTO.name,
                mimeType = "image/jpeg",
                sizeBytes = img2.length(),
                sourceMiniApp = "CAMERA",
            ),
        )
        val art2 = db.artifactDao().getById(art2Id)!!

        val step1 = repo.addWorkspacePhotoStep(project.id, art1)
        val step2 = repo.addWorkspacePhotoStep(project.id, art2)
        assertNotNull(step1)
        assertNotNull(step2)

        val updatedStep1 = repo.updateStep(step1!!, "Open AI Studio", "Tap Create Prompt.", isIncluded = true)
        assertEquals("Open AI Studio", updatedStep1.stepTitle)
        assertEquals("Tap Create Prompt.", updatedStep1.actionInstruction)

        val reordered = repo.moveStep(project.id, step2!!.id, -1)
        assertEquals(2, reordered.size)
        assertEquals(step2.id, reordered[0].id)
        assertEquals(0, reordered[0].orderIndex)
        assertEquals(step1.id, reordered[1].id)
        assertEquals(1, reordered[1].orderIndex)

        val remainingAfterDelete = repo.deleteStep(reordered[0])
        assertEquals(1, remainingAfterDelete.size)
        assertEquals(0, remainingAfterDelete[0].orderIndex)

        repo.deleteProject(project)
        val allProjects = repo.projects.first()
        assertFalse(allProjects.any { it.id == project.id })

        db.close()
    }
}
