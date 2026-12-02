package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.use
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Deleting files: a model removed or a download cancelled, and what is asked of it meanwhile. */
class ModelRepositoryRemovalTest : ModelRepositoryFixture() {
    @Test fun removingTheDefaultUnpinsIt() =
        runBlocking {
            testHub.install(swift)
            settings.pinDefault(swift.toString())
            repository().remove(swift)
            assertNull(settings.settings.first().defaultModel)
            assertFalse(testHub.onPhone(swift))
        }

    @Test fun removingAModelNotTheDefaultKeepsThePin() =
        runBlocking {
            testHub.install(swift, other)
            settings.pinDefault(other.toString())
            repository().remove(swift)
            assertEquals(other.toString(), settings.settings.first().defaultModel)
        }

    @Test fun removingAModelInUseReleasesItFirst() =
        runBlocking {
            testHub.install(swift)
            val host = host()
            host.use(swift, LoadConfig())
            // read as the host turns idle, on the thread that makes it so: the files must still be there then
            val onPhoneWhenIdle = CompletableDeferred<Boolean>()
            val watch =
                CoroutineScope(Dispatchers.Unconfined).also(scopes::add).launch {
                    host.state.first { it is HostState.Idle }
                    onPhoneWhenIdle.complete(testHub.onPhone(swift))
                }
            assertFalse("loaded before the remove", watch.isCompleted)
            repository(host).remove(swift)
            assertTrue("released before its files went", withTimeout(5_000) { onPhoneWhenIdle.await() })
            assertFalse(testHub.onPhone(swift))
        }

    @Test fun aLoadAskedForWhileItsModelIsRemovedFindsNoFile() =
        runBlocking {
            testHub.install(swift)
            val host = host()
            val closed = CompletableDeferred<Unit>()
            val mayDelete = CompletableDeferred<Unit>()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also(scopes::add)
            val repo =
                ModelRepository(
                    hub,
                    settings,
                    scheduler,
                    scope,
                    object : ModelInUse {
                        override suspend fun <T> removing(key: HfModel, delete: suspend () -> T): T =
                            host.removing(key) {
                                closed.complete(Unit)
                                mayDelete.await()
                                delete()
                            }
                    },
                )
            val removal = async { repo.remove(swift) }
            withTimeout(5_000) { closed.await() }
            // between letting the model go and deleting its files
            val load = async { runCatching { host.hold(swift, LoadConfig()) } }
            letAWrongActionLand()
            mayDelete.complete(Unit)
            assertTrue(withTimeout(10_000) { removal.await() })
            val error = withTimeout(10_000) { load.await() }.exceptionOrNull()
            assertTrue("a model being removed was loaded; the load ended with $error", error is NotOnPhone)
        }

    @Test fun removingAModelAReplyStreamsFromWaitsForTheReply() =
        runBlocking {
            testHub.install(swift)
            val host = host()
            val lease = host.hold(swift, LoadConfig())
            val removal = async { repository(host).remove(swift) }
            // the remove has closed the 0.8B and now waits in that close for the reply's lease
            eventually("the remove closes the 0.8B") { host.state.value == HostState.Idle }
            letAWrongActionLand()
            assertFalse(removal.isCompleted)
            assertTrue("still on the phone", testHub.onPhone(swift))
            lease.release()
            withTimeout(10_000) { removal.await() }
            assertFalse(testHub.onPhone(swift))
        }

    @Test fun removingTheModelALoadWaitsToReplaceWaitsForItsReply() =
        runBlocking {
            testHub.install(swift, other)
            val host = host()
            val lease = host.hold(swift, LoadConfig())
            val next = async { host.hold(other, LoadConfig()) }
            eventually("the load waits to replace the 0.8B") {
                (host.state.value as? HostState.Waking)?.outgoing?.key == swift
            }
            val removal = async { repository(host).remove(swift) }
            eventually("the remove stops the 0.8B's work") { swift in scheduler.cancelled }
            // the host shows no sign of a close waiting on an outgoing model, so give a wrong delete time to happen
            letAWrongActionLand()
            assertTrue("still on the phone", testHub.onPhone(swift))
            // the 0.8B's reply ends: it closes and is deleted, and the load waiting to replace it goes on
            lease.release()
            withTimeout(10_000) { removal.await() }
            assertFalse(testHub.onPhone(swift))
            val held = withTimeout(10_000) { next.await() }
            assertEquals(other, (host.state.value as HostState.Ready).key)
            held.release()
        }

    @Test fun removingAModelTwiceDuringItsReplyDeletesItOnlyAfterTheReply() =
        runBlocking {
            testHub.install(swift)
            val host = host()
            val lease = host.hold(swift, LoadConfig())
            // one repository, as in the app: its deletions run one at a time (the hub's delete of one model, run twice
            // at once, meets its own files gone mid-way)
            val repo = repository(host)
            val first = async { repo.remove(swift) }
            val second = async { repo.remove(swift) }
            eventually("the first remove closes the 0.8B") { host.state.value == HostState.Idle }
            eventually("both removes stop the 0.8B's work") { scheduler.cancelled.count { it == swift } == 2 }
            // the host shows no sign of a second close waiting on the same model, so give a wrong delete time to happen
            letAWrongActionLand()
            assertFalse(first.isCompleted)
            assertFalse(second.isCompleted)
            assertTrue("still on the phone", testHub.onPhone(swift))
            lease.release()
            withTimeout(10_000) {
                first.await()
                second.await()
            }
            assertFalse(testHub.onPhone(swift))
        }

    @Test fun removingTheNextModelAndThenTheOutgoingOneDeletesNeitherUnderAReply() =
        runBlocking {
            testHub.install(swift, other)
            val host = host()
            val lease = host.hold(swift, LoadConfig())
            val next = async { host.hold(other, LoadConfig()) }
            eventually("the load waits to replace the 0.8B") {
                (host.state.value as? HostState.Waking)?.outgoing?.key == swift
            }
            val removeNext = async { repository(host).remove(other) }
            eventually("the remove closes the next model") { host.state.value == HostState.Idle }
            val removeOutgoing = async { repository(host).remove(swift) }
            eventually("the remove stops the 0.8B's work") { swift in scheduler.cancelled }
            // the host shows no sign of a close waiting on an outgoing model, so give a wrong delete time to happen
            letAWrongActionLand()
            assertFalse(removeOutgoing.isCompleted)
            assertTrue("still on the phone", testHub.onPhone(swift))
            lease.release()
            withTimeout(10_000) { removeOutgoing.await() }
            assertFalse(testHub.onPhone(swift))
            // the turn that waited for the other model gets it, and it is deleted once that turn ends
            withTimeout(10_000) { next.await() }.release()
            withTimeout(10_000) { removeNext.await() }
            assertFalse(testHub.onPhone(other))
        }

    @Test fun aGetWhileTheSameDownloadIsCancelledStartsAfterIt() =
        runBlocking {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            // the transfer hasn't let go of its files yet, so the cancel waits before it deletes them
            testHub.downloading(swift)
            val cancelled = repo.cancel(swift)
            eventually("the cancel stops the work") { swift in scheduler.cancelled }
            repo.get(swift)
            letAWrongActionLand()
            testHub.stop(swift)
            assertTrue(withTimeout(10_000) { cancelled.await() })
            repo.settle()
            assertEquals("the new Get is still listed", listOf(swift), repo.downloading.first())
            scheduler.awaitEnqueued(swift, swift)
            assertEquals(listOf(swift), scheduler.running)
        }

    @Test fun aCancelAfterANewGetTakesItsPlace() =
        runBlocking {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            testHub.downloading(swift)
            val first = repo.cancel(swift)
            eventually("the first cancel stops the work") { swift in scheduler.cancelled }
            repo.get(swift)
            val second = repo.cancel(swift)
            eventually("the second cancel is under way") { scheduler.cancelled.count { it == swift } == 2 }
            testHub.stop(swift)
            withTimeout(10_000) {
                first.await()
                second.await()
            }
            repo.settle()
            assertEquals("only the first Get ran", listOf(swift), scheduler.enqueued.toList())
            assertEquals(emptyList<HfModel>(), repo.downloading.first())
        }

    @Test fun anotherModelsDownloadDoesNotWaitForACancel() =
        runBlocking {
            val repo = repository()
            testHub.downloading(swift)
            val cancelled = repo.cancel(swift)
            repo.get(other)
            scheduler.awaitEnqueued(other)
            assertFalse("the cancel still waits for its transfer", cancelled.isCompleted)
            testHub.stop(swift)
            assertTrue(withTimeout(10_000) { cancelled.await() })
        }

    @Test fun filesThatCantBeDeletedAnswerFalseAndKeepTheModel() =
        runBlocking {
            testHub.install(swift)
            settings.pinDefault(swift.toString())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also(scopes::add)
            var fails = true
            val repo =
                ModelRepository(
                    hub,
                    settings,
                    scheduler,
                    scope,
                    object : ModelInUse {
                        override suspend fun <T> removing(key: HfModel, delete: suspend () -> T): T =
                            if (fails) throw IOException("the lock can't be opened") else delete()
                    },
                )
            assertFalse(repo.remove(swift))
            assertTrue(testHub.onPhone(swift))
            assertEquals("still the default", swift.toString(), settings.settings.first().defaultModel)
            fails = false
            assertTrue("the next try goes through", repo.remove(swift))
            assertFalse(testHub.onPhone(swift))
            assertEquals(null, settings.settings.first().defaultModel)
        }

    @Test fun aCancelThatCantStopTheWorkKeepsTheFiles() =
        runBlocking {
            testHub.install(swift)
            val repo = repository()
            scheduler.cancelFailure = IllegalStateException("WorkManager's database is gone")
            repo.remove(swift)
            assertTrue("the work may still be writing, so its files stay", testHub.onPhone(swift))
            assertEquals(listOf(swift), repo.library.first().map { it.key })
            repo.remove(swift) // the next try goes through
            assertFalse(testHub.onPhone(swift))
        }
}
