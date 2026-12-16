package com.nourtube.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AppResultTest {

    @Test
    fun `fold calls onSuccess for Success`() {
        val result: AppResult<Int> = AppResult.Success(42)

        val output = result.fold(onSuccess = { it * 2 }, onFailure = { -1 })

        assertEquals(84, output)
    }

    @Test
    fun `fold calls onFailure for Failure`() {
        val result: AppResult<Int> = AppResult.Failure(AppError("boom"))

        val output = result.fold(onSuccess = { it }, onFailure = { -1 })

        assertEquals(-1, output)
    }
}
