package com.example.cafepos.core

import com.example.cafepos.core.Fixtures.catalog
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.catalog.validate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {
    private fun violations(s: Selection) = validate(s, catalog.product(s.productId)!!, catalog)

    @Test fun `TC-01 latte with no size is blocked`() {
        val v = violations(Selection("latte"))
        assertEquals(listOf("size"), v.map { it.ruleId })
        assertTrue(v.single().message.contains("size is required"))
    }

    @Test fun `TC-02 americano regular with three extra shots is blocked by shots max 2`() {
        val v = violations(Selection("americano", "regular", mapOf("extra_shot" to 3)))
        assertEquals(listOf("shots"), v.map { it.ruleId })
        assertTrue(v.single().message.contains("max 2"))
    }

    @Test fun `TC-03 hazelnut without milk violates R1`() {
        val v = violations(Selection("latte", "regular", mapOf("hazelnut" to 1)))
        assertEquals(listOf("R1"), v.map { it.ruleId })
        assertEquals("Hazelnut requires Oat or Almond (R1)", v.single().message)
    }

    @Test fun `TC-04 lists both syrup distinct limit and R2`() {
        val v = violations(Selection("latte", "large", mapOf("almond" to 1, "caramel" to 1, "hazelnut" to 1, "vanilla" to 1)))
        assertEquals(setOf("syrup", "R2"), v.map { it.ruleId }.toSet())
        assertEquals(2, v.size)
        assertTrue(v.first { it.ruleId == "syrup" }.message.contains("at most 2 different"))
        assertEquals("Almond excludes Caramel (R2)", v.first { it.ruleId == "R2" }.message)
    }

    @Test fun `valid selections X Y Z have no violations`() {
        assertTrue(violations(Fixtures.X).isEmpty())
        assertTrue(violations(Fixtures.Y).isEmpty())
        assertTrue(violations(Fixtures.Z).isEmpty())
    }

    @Test fun `group only applies to products that list it - iced tea has no milk`() {
        val v = violations(Selection("iced_tea", "regular", mapOf("oat" to 1)))
        assertEquals(listOf("milk"), v.map { it.ruleId })
    }

    @Test fun `max per option on syrup`() {
        val v = violations(Selection("latte", "regular", mapOf("vanilla" to 2)))
        assertEquals(listOf("syrup"), v.map { it.ruleId })
        assertTrue(v.single().message.contains("Vanilla at most 1"))
    }

    @Test fun `milk max 1 counts total units across options`() {
        val v = violations(Selection("latte", "regular", mapOf("oat" to 1, "almond" to 1)))
        assertEquals(listOf("milk"), v.map { it.ruleId })
    }

    @Test fun `product without sizes rejects a size and unknown option is reported`() {
        val v = violations(Selection("croissant", "large", mapOf("ghost" to 1)))
        assertEquals(setOf("size", "option"), v.map { it.ruleId }.toSet())
    }

    @Test fun `returns all violations at once`() {
        val v = violations(Selection("latte", null, mapOf("extra_shot" to 3, "hazelnut" to 1, "vanilla" to 1, "caramel" to 1)))
        assertEquals(setOf("size", "shots", "syrup", "R1"), v.map { it.ruleId }.toSet())
    }
}
