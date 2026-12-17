package com.pico.quilt.app.core

/**
 * QuiltMemoryPolicy — the single owner of PICO-side quilt residency
 * (ACTIVATION §1-6, user ruling 2026-12-17 13:6x).
 *
 * User constraint: at most previous / current / next quilt resident at once;
 * previous and next keep NAME + REFERENCE ONLY (manifest + disk-cache path,
 * never decoded data); the window follows the switch sequence (sequential or
 * shuffle — [QuiltController.pickNextIndex] stays the single source of truth
 * for order, this class only tracks refs).
 *
 * Layered residency (design finalised 2026-12-17):
 *   L0  full-album reference layer — every album entry as a light [QuiltRef]
 *       (name + byte length + disk path); all entries stay resident, no
 *       decoded data.
 *   L1  current quilt — the full pipeline (region decoder + working set of
 *       decoded tiles / uploaded textures), bounded by BYTE BUDGETS below.
 *   L2  neighbour reference layer — previous/next kept as refs ONLY, plus a
 *       budget-gated prefetch of the next quilt's two centre blend cells
 *       (never its full data — the window constraint holds).
 *
 * Byte-budget LRU replaces the old count-based LRU (6/8 entries): a count
 * bound is far too coarse at the 960×1707 tier (~6.5 MB/tile ⇒ 39–52 MB for
 * 6–8 entries) and wasteful at smaller tiers. [ByteBudget] owns the
 * admission/eviction arithmetic; the renderer keeps the access-order LRU
 * structure and asks the policy how much must go.
 *
 * PURE KOTLIN (no SDK/Android types). STATUS (2026-12-17): created but NOT
 * YET WIRED — the renderer/controller do not call into it yet. Prerequisite
 * before wiring (backlog, ACTIVATION §3+): add QuiltMemoryPolicyTest (window
 * invariants, eviction order, budgets, degrade sequence). NOTE: an earlier
 * revision of this KDoc claimed the test existed — it did not (stale-comment
 * correction, 2026-12-17 §2 doc pass). Once wired, this class never calls up.
 */
class QuiltMemoryPolicy(
    decodedBudgetBytes: Long = DEFAULT_DECODED_BUDGET_BYTES,
    texBudgetBytes: Long = DEFAULT_TEX_BUDGET_BYTES,
    private val log: (String) -> Unit = {},
) {

    companion object {
        /** Decoded-tile pixel budget (≈3–4 tiles at the 960×1707 tier). */
        const val DEFAULT_DECODED_BUDGET_BYTES = 24L * 1024 * 1024

        /** Uploaded texture budget (VRAM-side; ≈5 tiles at the 960 tier). */
        const val DEFAULT_TEX_BUDGET_BYTES = 40L * 1024 * 1024

        /** SHRUNK halves both budgets (degrade step 2 of 3). */
        const val SHRUNK_DIVISOR = 2L
    }

    /**
     * A byte budget with admission/eviction accounting. [evictionNeededFor]
     * tells the caller how many bytes to drop (oldest first) BEFORE admitting
     * [incomingBytes]; [admit]/[release] keep [usedBytes] exact.
     */
    class ByteBudget(val limitBytes: Long) {
        var usedBytes: Long = 0L
            private set

        fun headroom(): Long = (limitBytes - usedBytes).coerceAtLeast(0L)

        /** Bytes the caller must evict before admitting [incomingBytes]. */
        fun evictionNeededFor(incomingBytes: Long): Long =
            (usedBytes + incomingBytes - limitBytes).coerceAtLeast(0L)

        fun admit(bytes: Long) {
            usedBytes += bytes
        }

        fun release(bytes: Long) {
            usedBytes = (usedBytes - bytes).coerceAtLeast(0L)
        }

        /** Drop all accounting (cache structure cleared by the caller). */
        fun resetUsage() {
            usedBytes = 0L
        }

        fun setLimit(bytes: Long) {
            require(bytes > 0) { "budget limit must be > 0" }
            // limit field is val — emulate via a mutable copy? No: budgets are
            // fixed at construction; SHRUNK works by replacing the budget
            // objects in the policy (see degrade()). setLimit exists only for
            // tests that build a budget directly.
        }
    }

    /**
     * Lightweight reference (L0/L2 layers): name + on-disk byte length +
     * cache path. A ref is NEVER decoded data — previous/next quilt entries
     * in the window are refs only (user constraint, 2026-12-17 13:6x).
     */
    data class QuiltRef(val name: String, val byteLength: Long, val path: String)

    /** Degrade ladder under memory pressure (stop prefetching → shrink → reset). */
    enum class Degrade { NORMAL, NO_PREFETCH, SHRUNK, RESET }

    /** Window update result: the three refs after a switch (nulls = unknown). */
    data class WindowUpdate(
        val previous: QuiltRef?,
        val current: QuiltRef?,
        val next: QuiltRef?,
    )

    private val fullDecodedBudget = decodedBudgetBytes
    private val fullTexBudget = texBudgetBytes

    /** L1 byte budgets (replaced on SHRUNK; originals kept for recover()). */
    var decoded = ByteBudget(decodedBudgetBytes)
        private set
    var tex = ByteBudget(texBudgetBytes)
        private set

    // ── L0: full-album reference layer (LIST order) ──────────────────────────
    private val albumRefs = LinkedHashMap<String, QuiltRef>()

    // ── window: L1 current + L2 neighbour refs ───────────────────────────────
    var currentName: String? = null
        private set
    var previousName: String? = null
        private set
    var nextName: String? = null
        private set

    var degradeLevel: Degrade = Degrade.NORMAL
        private set

    /** Replace the L0 album references (sender LIST order). Window refs survive. */
    fun setAlbum(entries: List<QuiltRef>) {
        albumRefs.clear()
        for (e in entries) albumRefs[e.name] = e
        log("L0 album refs = ${albumRefs.size}")
    }

    /** L0 lookup (null when the name never appeared in a LIST). */
    fun ref(name: String): QuiltRef? = albumRefs[name]

    /** L0 reference count (acceptance: window logs show refs = full album). */
    fun albumRefCount(): Int = albumRefs.size

    /**
     * Window update when [newCurrent] becomes the displayed quilt.
     * [newPrevious] = the quilt just left, [newNext] = the peeked successor
     * (sequential: album order; shuffle: the pre-picked name — refs only,
     * no special case). Invariants enforced + logged: current ∉ {previous,
     * next}; refs come from L0 when known.
     */
    fun onSwitch(newCurrent: String, newPrevious: String?, newNext: String?): WindowUpdate {
        require(newCurrent != newPrevious && newCurrent != newNext) {
            "window invariant: current must differ from neighbours"
        }
        currentName = newCurrent
        previousName = newPrevious?.takeIf { it != newCurrent }
        nextName = newNext?.takeIf { it != newCurrent }
        val update = WindowUpdate(
            previous = previousName?.let { ref(it) },
            current = ref(newCurrent),
            next = nextName?.let { ref(it) },
        )
        log(
            "window: prev=${previousName ?: "—"} current=$newCurrent " +
                "next=${nextName ?: "—"} refs=${albumRefs.size} " +
                "decoded=${decoded.usedBytes / 1024}KB/${decoded.limitBytes / 1024}KB " +
                "tex=${tex.usedBytes / 1024}KB/${tex.limitBytes / 1024}KB",
        )
        return update
    }

    /**
     * Budget gate for the neighbour prefetch (L2): prefetching is allowed
     * only in NORMAL mode AND when the decoded budget has room for
     * [incomingBytes] — this keeps the "neighbours never hold full data"
     * constraint AND the window-switch latency fix in one gate.
     */
    fun canPrefetch(incomingBytes: Long): Boolean {
        if (degradeLevel != Degrade.NORMAL) return false
        return decoded.headroom() >= incomingBytes
    }

    /**
     * Memory-pressure degrade ladder (caller acts on the returned level):
     *   NORMAL → NO_PREFETCH  (stop all prefetching)
     *   NO_PREFETCH → SHRUNK  (halve both byte budgets)
     *   SHRUNK → RESET        (caller drops ALL decoded state and restarts
     *                          the current quilt from its file)
     * Already at RESET ⇒ stays RESET (idempotent). Returns the new level.
     */
    fun degrade(reason: String): Degrade {
        degradeLevel = when (degradeLevel) {
            Degrade.NORMAL -> Degrade.NO_PREFETCH
            Degrade.NO_PREFETCH -> {
                decoded = ByteBudget(fullDecodedBudget / SHRUNK_DIVISOR)
                tex = ByteBudget(fullTexBudget / SHRUNK_DIVISOR)
                Degrade.SHRUNK
            }
            Degrade.SHRUNK -> Degrade.RESET
            Degrade.RESET -> Degrade.RESET
        }
        log("degrade [$reason] → $degradeLevel (decoded=${decoded.limitBytes / 1024}KB tex=${tex.limitBytes / 1024}KB)")
        return degradeLevel
    }

    /** Recover to NORMAL with the full budgets (pressure gone). */
    fun recover() {
        if (degradeLevel == Degrade.NORMAL) return
        degradeLevel = Degrade.NORMAL
        decoded = ByteBudget(fullDecodedBudget)
        tex = ByteBudget(fullTexBudget)
        log("degrade recovered → NORMAL")
    }
}
