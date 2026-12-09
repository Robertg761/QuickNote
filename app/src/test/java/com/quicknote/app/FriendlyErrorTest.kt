package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FriendlyErrorTest {
    private fun raw(msg: String) =
        """API error 400: 400: {"type":"error","error":{"type":"invalid_request_error","message":"$msg"},"request_id":"req_1"}"""

    @Test fun creditBalance() {
        val out = readableError(raw("Your credit balance is too low to access the Anthropic API."))!!
        assertEquals("Your Anthropic account is out of credits. Add credits at console.anthropic.com, then tap Retry.", out)
    }

    @Test fun unknownMessageIsPlain() {
        val out = readableError(raw("output_config.format: something unsupported"))!!
        assertEquals("Claude couldn't organize this: output_config.format: something unsupported", out)
        assertFalse(out.contains("{"))
    }

    @Test fun plainErrorsPassThrough() {
        assertEquals("No connection.", readableError("No connection."))
    }
}
