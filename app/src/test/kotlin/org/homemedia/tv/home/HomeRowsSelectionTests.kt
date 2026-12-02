package org.homemedia.tv.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class HomeRowsSelectionTests : FunSpec({
	// Recent + Favourite channels went in above "My media", then upstream rows, then a country row at the bottom
	val rows = listOf(true, true, false, false, true)

	test("selection that followed the first upstream row down goes back to the top") {
		HomeMediaHomeRows.selectionWasPushedDown(rows, 2) shouldBe true
	}

	test("selection already at the top stays") {
		HomeMediaHomeRows.selectionWasPushedDown(rows, 0) shouldBe true
	}

	test("a row the user moved to further down is left alone") {
		HomeMediaHomeRows.selectionWasPushedDown(rows, 3) shouldBe false
		HomeMediaHomeRows.selectionWasPushedDown(rows, 4) shouldBe false
	}

	test("one channel row above: row 1 was pushed down, row 2 was not") {
		val one = listOf(true, false, false)
		HomeMediaHomeRows.selectionWasPushedDown(one, 1) shouldBe true
		HomeMediaHomeRows.selectionWasPushedDown(one, 2) shouldBe false
	}

	test("no channel rows: only row 0 counts as the top") {
		HomeMediaHomeRows.selectionWasPushedDown(listOf(false, false), 0) shouldBe true
		HomeMediaHomeRows.selectionWasPushedDown(listOf(false, false), 1) shouldBe false
	}
})
