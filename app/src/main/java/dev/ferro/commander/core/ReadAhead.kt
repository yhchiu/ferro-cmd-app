package dev.ferro.commander.core

import java.util.concurrent.Semaphore
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Fetches what comes next while somebody reads [source] from front to back. A server then needs the
 * time for its answer once for many blocks. [source] has to allow reads from several threads.
 *
 * The first read at any place goes to [source] as it is. Only when the next one goes on from there,
 * blocks are fetched ahead, never more than what was read there before, and at most [parallel] at
 * once. Two places can take turns, as in films whose sound is stored apart from the pictures.
 */
internal class ReadAhead(
    private val source: RangeReader, private val parallel: Int, private val budget: Budget = shared,
) : RangeReader(source.size) {
    /** What all files together may use. Without any of it left, a file is read as if this class was not there. */
    class Budget(blocks: Int, threads: Int) {
        val blocks = Semaphore(blocks)
        val threads = Semaphore(threads)
    }

    private enum class State { Waiting, Running, Ready, Failed, Dropped }

    private class Block(val start: Long, val length: Int) {
        val end get() = start + length
        var data: ByteArray? = null
        @Volatile var state = State.Waiting
    }

    /** A place from which somebody reads on. Its blocks follow each other without gaps. */
    private class Lane(var next: Long, var consumed: Long) {
        val blocks = ArrayDeque<Block>()
        val end get() = blocks.lastOrNull()?.end ?: next
        operator fun contains(offset: Long) = offset == next || (blocks.isNotEmpty() && offset in blocks.first().start until end)
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    /** The one read last comes last. */
    private val lanes = ArrayDeque<Lane>()
    /** Where the last reads at other places ended, and how long they were. */
    private val starts = ArrayDeque<Pair<Long, Int>>()
    private val queue = ArrayDeque<Block>()
    private var workers = 0
    private var released = false
    private val reach = minOf(parallel, LANE_BLOCKS - 1) * BLOCK.toLong()

    override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
        val lane = lock.withLock {
            if (released) throw StorageError(ErrorCode.READER_CLOSED)
            val lane = lanes.firstOrNull { offset in it } ?: follow(offset) ?: return@withLock null
            val block = advance(lane, offset, length) ?: return@withLock lane
            // Do not stand in line behind what was ordered for another place.
            if (queue.remove(block)) load(block)
            while (block.state == State.Running) changed.await()
            val data = block.data ?: return@withLock lane // An error, which may be over by now.
            val from = (offset - block.start).toInt()
            val count = minOf(block.length - from, length)
            data.copyInto(buffer, start, from, from + count)
            moveOn(lane, offset + count)
            return count
        }
        var done = 0
        while (done < length) done += source.readAt(offset + done, buffer, start + done, length - done)
        lock.withLock {
            if (lane != null) moveOn(lane, offset + done) else {
                if (starts.size == STARTS) starts.removeFirst()
                starts.add(offset + done to done)
            }
        }
        return done
    }

    private fun moveOn(lane: Lane, to: Long) {
        if (to <= lane.next) return
        lane.consumed += to - lane.next
        lane.next = to
    }

    /** A new lane if [offset] is where another read has ended. Otherwise this is a jump. */
    private fun follow(offset: Long): Lane? {
        val before = starts.firstOrNull { it.first == offset }
        if (before == null) {
            for (lane in lanes) {
                while (lane.blocks.lastOrNull()?.state == State.Waiting) drop(lane.blocks.removeLast())
                lane.consumed = 0
            }
            return null
        }
        starts.remove(before)
        if (lanes.size == LANES) lanes.removeFirst().blocks.forEach(::drop)
        return Lane(offset, before.second.toLong()).also(lanes::add)
    }

    /** Frees what is done with, orders what comes next, and returns the block at [offset] if there is one. */
    private fun advance(lane: Lane, offset: Long, length: Int): Block? {
        lanes.remove(lane)
        lanes.add(lane)
        while (lane.blocks.firstOrNull()?.let { it.end <= offset || it.state == State.Failed } == true) drop(lane.blocks.removeFirst())
        // After a failure the next block no longer starts here.
        if (lane.blocks.firstOrNull()?.let { it.start > offset } == true) {
            lane.blocks.forEach(::drop)
            lane.blocks.clear()
        }
        if (lane.blocks.isEmpty()) lane.next = offset
        val wanted = offset + length
        val ahead = minOf(reach, lane.consumed + length)
        val target = minOf(size, wanted + ahead)
        if (lane.end < minOf(size, wanted) || target - lane.end >= minOf(BLOCK.toLong(), ahead)) {
            while (lane.end < target && lane.blocks.size < LANE_BLOCKS) {
                val help = workers < parallel && budget.threads.tryAcquire()
                if (help) workers++
                val block = if (workers > 0 && budget.blocks.tryAcquire()) {
                    Block(lane.end, minOf(BLOCK.toLong(), target - lane.end).toInt()).also(lane.blocks::add).also(queue::add)
                } else null
                if (help) threads.execute(::work)
                if (block == null) break
            }
        }
        return lane.blocks.firstOrNull()
    }

    private fun drop(block: Block) {
        when (block.state) {
            State.Waiting -> { queue.remove(block); budget.blocks.release() }
            State.Ready -> budget.blocks.release()
            // Its thread does the rest, or has done so.
            State.Running, State.Failed, State.Dropped -> Unit
        }
        block.data = null
        block.state = State.Dropped
    }

    /** Called with the lock, which is free while the data is on its way. */
    private fun load(block: Block) {
        block.state = State.Running
        lock.unlock()
        val data = try {
            ByteArray(block.length).also { data ->
                var done = 0
                while (done < data.size && block.state == State.Running) done += source.readAt(block.start + done, data, done)
            }
        } catch (_: Throwable) {
            null
        } finally {
            lock.lock()
        }
        if (block.state == State.Running && data != null) {
            block.data = data
            block.state = State.Ready
        } else {
            if (block.state == State.Running) block.state = State.Failed
            budget.blocks.release()
        }
        changed.signalAll()
    }

    private fun work() {
        val last = lock.withLock {
            while (true) load(queue.removeFirstOrNull() ?: break)
            budget.threads.release()
            --workers == 0 && released
        }
        // Nobody waits for an answer on a handle that is closed already.
        if (last) runCatching { source.close() }
    }

    override fun release() {
        val idle = lock.withLock {
            released = true
            lanes.forEach { it.blocks.forEach(::drop) }
            lanes.clear()
            changed.signalAll()
            workers == 0
        }
        if (idle) source.close()
    }

    companion object {
        const val BLOCK = 256 * 1024
        private const val LANES = 2
        private const val LANE_BLOCKS = 8
        private const val STARTS = 4

        /**
         * 24 MiB, of which a file takes 4 MiB at most, and no more than a quarter of what the system allows
         * the app. An answer on its way needs memory in the library that receives it, too, so there are
         * fewer threads than blocks.
         */
        private val shared = Budget(
            blocks = minOf(96, (Runtime.getRuntime().maxMemory() / 4 / BLOCK).toInt()), threads = 24,
        )
        private val threads = ThreadPoolExecutor(0, Int.MAX_VALUE, 10, TimeUnit.SECONDS, SynchronousQueue()) {
            Thread(it, "FerroReadAhead").apply { isDaemon = true }
        }
    }
}
