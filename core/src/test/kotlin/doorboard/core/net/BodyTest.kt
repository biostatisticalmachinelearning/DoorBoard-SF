package doorboard.core.net

import org.junit.Assert.assertEquals
import org.junit.Test

class BodyTest {
    @Test fun `strips a leading byte-order mark`() = assertEquals("{}", Body.stripBom("﻿{}"))
    @Test fun `leaves bodies without one untouched`() = assertEquals("{}", Body.stripBom("{}"))
    @Test fun `only strips at the start`() = assertEquals("{\"a\":\"﻿\"}", Body.stripBom("{\"a\":\"﻿\"}"))
}
