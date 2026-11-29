package com.suhel.llamabro.hub.internal

/**
 * The points of a download, reclaim or delete where a test stops, or kills a process, to see the cache part-way
 * through a change. A hub reports them to the `onPhase` it was built with, which is nothing in production (D212).
 */
internal enum class HubPhase {
    /** The first 2 MiB of a body are written. */
    MidBody,

    /** A finished partial is about to be renamed to its blob. */
    BeforeRename,

    /** A blob is complete and its snapshot entry is about to be linked. */
    BeforeLink,

    /** An update's reclaim of the replaced copy is about to start. */
    Reclaim,

    /** A reclaim has read the records, holding a blob's lock. */
    ReclaimRead,

    /**
     * A file lock is held by another coroutine of this process, and this one waits for it. A best-effort check; a wait
     * on another process's lock is not reported.
     */
    LockWait,

    /** A delete has removed the snapshot entries and not yet their blobs. */
    DeleteEntries,
}
