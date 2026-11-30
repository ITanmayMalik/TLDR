package com.tldr.workspace.feature.projects.data

import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.notes.data.readNotes
import com.tldr.workspace.feature.vault.data.VaultStore
import com.tldr.workspace.feature.work.data.BurndownPoint
import com.tldr.workspace.feature.work.data.burndown
import com.tldr.workspace.feature.work.data.readTasks
import com.tldr.workspace.feature.work.data.storyPointTotals
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoWorkspaceTest {
    /** Verifies daily random distribution stays bounded and hits the exact sum. */
    @Test
    fun distributeRandomPointsHitsTargetAndRespectsBounds() {
        for (seed in 1..20) {
            val values = distributeRandomPoints(count = 20, total = 345, min = 7, max = 20, random = Random(seed))
            assertEquals(20, values.size)
            assertEquals(345, values.sum())
            assertTrue(values.all { it in 7..20 })
        }
    }

    /** Verifies the demo workspace contains a 3-week 371-point sprint almost finished with daily 7–20 pt completions. */
    @Test
    fun demoWorkspaceSeedsThreeWeekNearlyFinishedSprintAndSampleArtifacts() {
        val today = LocalDate.of(2026, 11, 29)
        for (seed in 1..5) {
            val project = demoProject(today = today, random = Random(seed))
            val sprintRecord = project.items("sprints").objects().single()
            val start = LocalDate.parse(sprintRecord.value("start"))
            val end = LocalDate.parse(sprintRecord.value("end"))
            assertEquals(DEMO_SPRINT_SPAN_DAYS, DAYS.between(start, end))
            assertEquals(today.plusDays(DEMO_SPRINT_DAYS_LEFT), end)

            val tasks = project.readTasks()
            val totals = storyPointTotals(tasks)
            assertEquals(DEMO_SPRINT_STORY_POINTS, totals.total)
            assertEquals(0, totals.unestimated)
            assertTrue("Expected remaining in 21..36, got ${totals.remaining}", totals.remaining in 21..36)
            assertTrue(tasks.all { (it.storyPoints ?: 0) in DEMO_TASK_MIN_POINTS..DEMO_TASK_MAX_POINTS })
            assertEquals(25, tasks.count { it.status == WorkStatus.Done })
            assertEquals(3, tasks.count { it.status != WorkStatus.Done })
            assertTrue(tasks.filter { it.status == WorkStatus.Done }.all {
                val completed = it.details.completedOn
                completed != null && !completed.isBefore(start) && !completed.isAfter(today)
            })
            assertTrue(tasks.filter { it.status != WorkStatus.Done }.all { it.details.completedOn == null })

            val pointBurndown = sprintRecord.burndown(today, liveRemaining = totals.remaining, byPoints = true)
            assertEquals(BurndownPoint(start, DEMO_SPRINT_STORY_POINTS), pointBurndown.baseline)
            assertEquals(totals.remaining, pointBurndown.points.last().remaining)
            assertEquals(today, pointBurndown.points.last().day)

            val expectedDates = (0..20).map { offset -> start.plusDays(offset.toLong()) }
            assertEquals(expectedDates, pointBurndown.points.map(BurndownPoint::day))
            val dailyDrops = pointBurndown.points.zipWithNext { prev, next -> prev.remaining - next.remaining }
            assertEquals(7, dailyDrops.count { it == 0 })
            assertTrue(dailyDrops.filter { it > 0 }.all { it in DEMO_TASK_MIN_POINTS..(3 * DEMO_TASK_MAX_POINTS) })

            val deviationsFromIdeal = pointBurndown.points.mapIndexed { dayOffset, entry ->
                entry.remaining - DEMO_SPRINT_STORY_POINTS * (DEMO_SPRINT_SPAN_DAYS - dayOffset).toDouble() / DEMO_SPRINT_SPAN_DAYS
            }
            assertTrue("Expected some days above ideal line", deviationsFromIdeal.any { it > 1.0 })
            assertTrue("Expected some days below ideal line", deviationsFromIdeal.any { it < -1.0 })

            if (seed == 1) {
                assertTrue(project.readNotes().any { it.comments.isNotEmpty() })
                val password = DEMO_PASSWORD.toCharArray()
                try {
                    val unlocked = VaultStore.unlock(DEMO_ID, project.value("vault"), password)
                    assertTrue(unlocked.entries.any { it.value("name") == "DEMO_API_KEY" })
                } finally {
                    password.fill('\u0000')
                }
            }
        }
    }
}
