package io.github.ih8legal.chillcabin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigTest {
    @Test
    fun targetPackageIsChill() =
        assertEquals("com.chilllive.chillwallpaperproject", BuildConfig.TARGET_PACKAGE)

    @Test
    fun buildIdIsSet() = assertTrue(BuildConfig.BUILD_ID.isNotBlank())
}
