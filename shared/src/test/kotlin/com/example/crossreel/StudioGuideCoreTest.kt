package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioGuideCoreTest {

    @Test
    fun steps_containsFourOrderedStepsWithCompleteCallouts() {
        val steps = StudioGuideCore.STEPS
        assertEquals(4, steps.size)

        steps.forEachIndexed { idx, step ->
            assertEquals(idx + 1, step.stepNumber)
            assertTrue("categoryBadge vuoto allo step ${idx + 1}", step.categoryBadge.isNotBlank())
            assertTrue("title vuoto allo step ${idx + 1}", step.title.isNotBlank())
            assertTrue("summary vuoto allo step ${idx + 1}", step.summary.isNotBlank())
            assertTrue("proTip vuoto allo step ${idx + 1}", step.proTip.isNotBlank())
            assertTrue("servono almeno 3 callout allo step ${idx + 1}", step.controls.size >= 3)
            step.controls.forEach { ctrl ->
                assertTrue(ctrl.keyBadge.isNotBlank())
                assertTrue(ctrl.actionTitle.isNotBlank())
                assertTrue(ctrl.explanation.isNotBlank())
            }
        }
    }
}
