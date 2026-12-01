package io.github.christiantwu.aevum.icons

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnedByTest {
    @Test fun `an app's icons belong to its package in its own profile`() {
        assertTrue(ownedBy("com.foo/.Main#0", "com.foo", 0))
        assertTrue(ownedBy("com.foo/com.foo.ui.Launch#10", "com.foo", 10))
    }

    @Test fun `another profile's copy of the app is not it`() {
        assertFalse(ownedBy("com.foo/.Main#10", "com.foo", 0))
        assertFalse(ownedBy("com.foo/.Main#1", "com.foo", 11))
        assertFalse(ownedBy("com.foo/.Main#11", "com.foo", 1))
    }

    @Test fun `a package whose name begins another's is not it`() {
        assertFalse(ownedBy("com.foobar/.Main#0", "com.foo", 0))
        assertFalse(ownedBy("com.foo.bar/.Main#0", "com.foo", 0))
    }
}
