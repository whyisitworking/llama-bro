package com.suhel.llamabro.testing

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.conversation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeTokenCountTest {
    @Test
    fun eachCountTakesTheNextAnswerAndItsRequestIsKept() =
        runBlocking {
            val fake =
                FakeLlamaBro {
                    tokenCount(12)
                    tokenCount(30)
                }
            val chat = fake.llamaBro.loadModel(ModelSource.file("/fake/model.gguf")).conversation("Be brief.")
            assertEquals(listOf(12, 30), listOf(chat.countTokens("Hi"), chat.countTokens("How are you?")))
            assertEquals(2, fake.countRequests.size)
            assertTrue(fake.countRequests.last(), "How are you?" in fake.countRequests.last())
            assertTrue("a count takes no reply", fake.chatRequests.isEmpty())

            val unscripted = runCatching { chat.countTokens("More?") }.exceptionOrNull()
            assertTrue("$unscripted", unscripted is LlamaBroException.ServerError)
            fake.close()
        }
}
