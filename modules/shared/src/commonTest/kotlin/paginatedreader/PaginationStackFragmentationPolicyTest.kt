package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PaginationStackFragmentationPolicyTest {

    private suspend fun plan(
        contentHeights: List<Int>,
        collapsedGaps: List<Int> = List(contentHeights.size) { 0 },
        trailingBottomMargins: List<Int> = List(contentHeights.size) { 0 },
        availableHeight: Int,
        fragmentableIndices: Set<Int> = emptySet(),
        fragmentableLeftovers: MutableMap<Int, Int> = mutableMapOf(),
        fragmentableResult: Boolean = true
    ): PaginationStackFragmentationPlan = planPaginationStackFragmentation(
        contentHeightsPx = contentHeights,
        collapsedGapsPx = collapsedGaps,
        trailingBottomMarginsPx = trailingBottomMargins,
        availableHeightPx = availableHeight,
        childCanFragment = { it in fragmentableIndices },
        childFragmentHeadFits = { index, leftoverPx ->
            fragmentableLeftovers[index] = leftoverPx
            fragmentableResult
        }
    )

    @Test
    fun `fitsEntirelyWhenEveryChildIncludingTrailingBottomMarginFits`() = runTest {
        val plan = plan(
            contentHeights = listOf(60, 30),
            collapsedGaps = listOf(0, 5),
            trailingBottomMargins = listOf(10, 5),
            availableHeight = 100
        )
        assertEquals(PaginationStackFragmentationPlan.FitsEntirely, plan)
    }

    @Test
    fun `fragmentsFirstChildWhenItAloneOverflowsAndIsFragmentable`() = runTest {
        val leftovers = mutableMapOf<Int, Int>()
        val plan = plan(
            contentHeights = listOf(400, 100),
            availableHeight = 300,
            fragmentableIndices = setOf(0, 1),
            fragmentableLeftovers = leftovers
        )
        assertEquals(PaginationStackFragmentationPlan.Fragmented(headCount = 0, splitChildIndex = 0), plan)
        assertEquals(300, leftovers[0])
    }

    @Test
    fun `fragmentsOverflowingChildBeforeFallingBackToCleanBreak`() = runTest {
        val leftovers = mutableMapOf<Int, Int>()
        val plan = plan(
            contentHeights = listOf(100, 300, 50),
            availableHeight = 200,
            fragmentableIndices = setOf(1),
            fragmentableLeftovers = leftovers
        )
        assertEquals(PaginationStackFragmentationPlan.Fragmented(headCount = 1, splitChildIndex = 1), plan)
        assertEquals(100, leftovers[1])
    }

    @Test
    fun `fallsBackToCleanBreakBetweenChildrenWhenOverflowingChildCannotFragment`() = runTest {
        val plan = plan(
            contentHeights = listOf(100, 300, 50),
            availableHeight = 200
        )
        assertEquals(PaginationStackFragmentationPlan.Fragmented(headCount = 1, splitChildIndex = null), plan)
    }

    @Test
    fun `nothingFitsWhenFirstChildCannotBePlacedOrFragmented`() = runTest {
        val plan = plan(
            contentHeights = listOf(400, 100),
            availableHeight = 300,
            fragmentableIndices = setOf(1)
        )
        assertEquals(PaginationStackFragmentationPlan.NothingFits, plan)
    }

    @Test
    fun `fragmentFitsRefusalFallsBackToCleanBreakOrNothingFits`() = runTest {
        val refused = plan(
            contentHeights = listOf(100, 300),
            availableHeight = 200,
            fragmentableIndices = setOf(1),
            fragmentableResult = false
        )
        assertEquals(PaginationStackFragmentationPlan.Fragmented(headCount = 1, splitChildIndex = null), refused)

        val refusedAtFirst = plan(
            contentHeights = listOf(400),
            availableHeight = 200,
            fragmentableIndices = setOf(0),
            fragmentableResult = false
        )
        assertEquals(PaginationStackFragmentationPlan.NothingFits, refusedAtFirst)
    }

    @Test
    fun `collapsedGapBeforeOverflowingChildIsDeductedFromLeftover`() = runTest {
        val leftovers = mutableMapOf<Int, Int>()
        plan(
            contentHeights = listOf(40, 100),
            collapsedGaps = listOf(0, 20),
            availableHeight = 100,
            fragmentableIndices = setOf(1),
            fragmentableLeftovers = leftovers
        )
        assertEquals(40, leftovers[1])
    }

    @Test
    fun `trailingBottomMarginOfLastChildCountsAgainstBudget`() = runTest {
        val fits = plan(
            contentHeights = listOf(60),
            trailingBottomMargins = listOf(40),
            availableHeight = 100
        )
        assertEquals(PaginationStackFragmentationPlan.FitsEntirely, fits)

        val overflows = plan(
            contentHeights = listOf(60),
            trailingBottomMargins = listOf(41),
            availableHeight = 100,
            fragmentableIndices = setOf(0),
            fragmentableResult = false
        )
        assertEquals(PaginationStackFragmentationPlan.NothingFits, overflows)
    }

    /**
     * The walker's plan can measure taller than the budget it was given (a mid-split child
     * laid out taller than its leftover). Returning it unverified made the paginator reject
     * the split and place a 30-page container on a single page; the retry has to shrink the
     * budget until the fragment really fits.
     */
    @Test
    fun `overshootingFragmentIsReplannedWithinASmallerBudget`() = runTest {
        val children = listOf(1, 2, 3, 4, 5)
        var measuredPlans = 0
        val fragment = splitStackFragmentWithinBudget<Int>(
            splitBudgetPx = 400,
            maxFragmentHeightPx = 400,
            split = { budget ->
                val headCount = (budget / 100).coerceIn(1, children.size - 1)
                children.take(headCount) to children.drop(headCount)
            },
            // Every child lays out 40px taller than the walker predicted.
            fragmentHeight = { head ->
                measuredPlans++
                head.size * 140
            }
        )
        assertEquals(children.take(2) to children.drop(2), fragment)
        assertEquals(2, measuredPlans)
    }

    @Test
    fun `fragmentThatNeverFitsFallsBackToTheSmallestPlan`() = runTest {
        val children = listOf(1, 2, 3)
        val fragment = splitStackFragmentWithinBudget<Int>(
            splitBudgetPx = 300,
            maxFragmentHeightPx = 300,
            split = { budget ->
                val headCount = (budget / 100).coerceIn(1, children.size - 1)
                children.take(headCount) to children.drop(headCount)
            },
            fragmentHeight = { head -> head.size * 100 + 500 }
        )
        assertEquals(children.take(2) to children.drop(2), fragment)
    }

    @Test
    fun `emptyListOrNonPositiveBudgetNeverFits`() = runTest {
        assertEquals(
            PaginationStackFragmentationPlan.NothingFits,
            plan(contentHeights = emptyList(), availableHeight = 100)
        )
        assertEquals(
            PaginationStackFragmentationPlan.NothingFits,
            plan(contentHeights = listOf(10), availableHeight = 0)
        )
    }

    @Test
    fun warAndPeaceKeepsTheSeventhMarginInsideThePage() = runTest {
        val heights = listOf(252, 252, 252, 252, 252, 252, 378, 252)
        suspend fun fit(limit: Int, fragment: Boolean) = planPaginationStackFragmentation(
            heights, List(8) { 0 }, List(8) { 11 }, limit, { fragment },
            { index, remaining ->
                assertEquals(6, index)
                assertEquals(377, remaining)
                true
            },
            independentMargins = true,
        )
        assertEquals(PaginationStackFragmentationPlan.Fragmented(6, null), fit(1966, false))
        assertEquals(PaginationStackFragmentationPlan.Fragmented(6, 6), fit(1966, true))
        assertEquals(PaginationStackFragmentationPlan.Fragmented(7, null), fit(1967, false))
    }

    @Test
    fun repeatedOnePixelOverflowEscapesTheSameBreak() = runTest {
        val items = (1..8).toList()
        val result = splitStackFragmentWithinBudget<Int>(
            1966, 1966,
            split = { budget ->
                val count = if (budget >= 1956) 7 else 6
                items.take(count) to items.drop(count)
            },
            fragmentHeight = { if (it.size == 7) 1967 else 1578 },
        )
        assertEquals(items.take(6) to items.drop(6), result)
    }
}
