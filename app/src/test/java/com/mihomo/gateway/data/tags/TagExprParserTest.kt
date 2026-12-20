package com.mihomo.gateway.data.tags

import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import org.junit.Assert.assertEquals
import org.junit.Test

class TagExprParserTest {

    @Test
    fun `tag names with spaces or keywords round trip through text`() {
        val tags = listOf(
            NodeTag(id = "t1", name = "A B"),
            NodeTag(id = "t2", name = "and")
        )
        val expr = TagExpr.And(
            listOf(
                TagExpr.Ref("t1"),
                TagExpr.Not(TagExpr.Ref("t2"))
            )
        )
        val text = TagExprParser.toText(expr, tags)
        val parsed = TagExprParser.parse(text, tags).getOrThrow()
        assertEquals(expr, parsed)
    }
}
