package com.kuryelog.logic.economics

import com.kuryelog.logic.orders.dataset.BetweenOrders
import org.junit.Assert.assertEquals
import org.junit.Test

/** S48-11: `between.jsonl` saat dilimi tablosu `OfferGeo.hourBlock` ile aynı (`:orders` `:economics`'e bağlanamadığından kopya). */
class BetweenHourBlockTest {
    @Test fun sameAsOfferGeo() {
        var m = -30.0
        while (m < 1500.0) {
            assertEquals("$m", OfferGeo.hourBlock(m), BetweenOrders.hourBlock(m))
            m += 0.5
        }
    }
}
