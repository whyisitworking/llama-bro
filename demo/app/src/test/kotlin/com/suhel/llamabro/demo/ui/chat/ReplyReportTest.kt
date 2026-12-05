package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.chat.ReplyReport
import com.suhel.llamabro.demo.chat.ReplyReporter
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.text.english
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** Reporting a reply from its menu (D265): what is sent, what a success and a failure leave, and one send per tap. */
class ReplyReportTest : ChatViewModelFixture() {
    /** Answers each send with the next of [answers] (then true), keeping what it was sent; [gate] holds each one. */
    private class FakeReporter(private val answers: MutableList<Boolean> = mutableListOf()) : ReplyReporter {
        val sent: MutableList<ReplyReport> = Collections.synchronizedList(mutableListOf())
        var gate: CompletableDeferred<Unit>? = null

        fun answer(vararg next: Boolean) = answers.addAll(next.toList())

        override suspend fun send(report: ReplyReport): Boolean {
            sent += report
            gate?.await()
            return synchronized(answers) { if (answers.isEmpty()) true else answers.removeAt(0) }
        }
    }

    /** A chat that has answered each of [questions]; its view model reports through [reporter]. */
    private suspend fun answered(reporter: ReplyReporter, vararg questions: String): ChatViewModel {
        val vm = viewModel(reporter = reporter)
        questions.forEachIndexed { index, question ->
            reply("answer ${index + 1}")
            vm.onText(question)
            vm.send()
            eventually("answer ${index + 1}") {
                vm.handle.messages.value.let { all ->
                    all.size == 2 * (index + 1) && all.all { it.state == MessageState.Done }
                }
            }
        }
        return vm
    }

    private fun ChatViewModel.limitLine() =
        limit.value
            ?.line
            ?.english

    @Test fun aReportCarriesTheReplyTheMessageJustBeforeItAndTheModel() =
        runBlocking {
            val reporter = FakeReporter()
            val vm = answered(reporter, "first question", "second question")
            vm.reports.start(3)
            vm.reports.edit("it was rude")
            vm.reports.send()
            eventually("sent") { reporter.sent.isNotEmpty() }
            assertEquals(
                listOf(
                    ReplyReport("answer 2", "second question", "unsloth/Qwen3.5-0.8B-GGUF", "Q4_K_M", "it was rude"),
                ),
                reporter.sent,
            )
        }

    @Test fun theNoteIsOptional() =
        runBlocking {
            val reporter = FakeReporter()
            val vm = answered(reporter, "hi")
            vm.reports.start(1)
            vm.reports.send()
            eventually("sent") { reporter.sent.isNotEmpty() }
            assertEquals("", reporter.sent.single().note)
        }

    @Test fun aReportSentClosesTheStepAndLeavesTheNoteOnTheLimitLine() =
        runBlocking {
            val vm = answered(FakeReporter(), "hi")
            vm.reports.start(1)
            assertEquals(
                1,
                vm.reports.step.value
                    ?.position,
            )
            var closed = false
            vm.reports.send { closed = true }
            eventually("the note") { vm.limitLine() == "Report sent. Thank you." }
            assertNull(vm.reports.step.value)
            assertTrue(closed)
            assertTrue(vm.limit.value?.dismissible == true)
        }

    @Test fun theNoteCanBeClosedAndAnotherReportShowsItAgain() =
        runBlocking {
            val vm = answered(FakeReporter(), "hi")
            vm.reports.start(1)
            vm.reports.send()
            eventually("the note") { vm.limitLine() == "Report sent. Thank you." }
            vm.notes.close(vm.limit.value)
            eventually("closed") { vm.limit.value == null }
            vm.reports.start(1)
            vm.reports.send()
            eventually("the note again") { vm.limitLine() == "Report sent. Thank you." }
        }

    @Test fun aMessageSentLaterEndsTheNote() =
        runBlocking {
            val vm = answered(FakeReporter(), "hi")
            vm.reports.start(1)
            vm.reports.send()
            eventually("the note") { vm.limitLine() == "Report sent. Thank you." }
            reply("more")
            vm.onText("and then")
            vm.send()
            eventually("the note is gone") { vm.limit.value == null }
        }

    @Test fun aFailureKeepsTheStepAndTheTypedNote() =
        runBlocking {
            val reporter = FakeReporter().apply { answer(false) }
            val vm = answered(reporter, "hi")
            vm.reports.start(1)
            vm.reports.edit("typed with care")
            vm.reports.send()
            eventually("failed") {
                vm.reports.step.value
                    ?.failed == true
            }
            val step = checkNotNull(vm.reports.step.value)
            assertEquals("typed with care", step.note)
            assertFalse(step.sending) // Send report works again
            assertNull(vm.limit.value) // nothing said it was sent
            // a second try goes through with the same note
            vm.reports.send()
            eventually("sent") { vm.limitLine() == "Report sent. Thank you." }
            assertEquals(listOf("typed with care", "typed with care"), reporter.sent.map { it.note })
            assertNull(vm.reports.step.value)
        }

    @Test fun aSecondTapWhileSendingSendsOnce() =
        runBlocking {
            val reporter = FakeReporter().apply { gate = CompletableDeferred() }
            val vm = answered(reporter, "hi")
            vm.reports.start(1)
            vm.reports.send()
            assertTrue(
                vm.reports.step.value
                    ?.sending == true,
            ) // Send report is disabled meanwhile
            vm.reports.send()
            vm.reports.send()
            eventually("one report on its way") { reporter.sent.size == 1 }
            reporter.gate?.complete(Unit)
            eventually("the note") { vm.limitLine() == "Report sent. Thank you." }
            assertEquals(1, reporter.sent.size)
        }

    @Test fun aReplyThatIsGoneCannotBeReported() =
        runBlocking {
            val reporter = FakeReporter()
            val vm = answered(reporter, "hi")
            vm.reports.start(7) // there is no such reply
            vm.reports.send()
            assertNull(vm.reports.step.value)
            assertTrue(reporter.sent.isEmpty())
        }

    @Test fun withoutAReporterNothingOpens() =
        runBlocking {
            val vm = viewModel()
            assertFalse(vm.reports.available)
            vm.reports.start(1)
            assertNull(vm.reports.step.value)
        }
}
