package dev.ferro.commander.core

internal class ListingLimit : StorageError(ErrorCode.LISTING_LIMIT)

/** Bound both the object count and the retained UTF-16 paths. */
internal class ListingBudget {
    private var remaining = 10_000
    private var characters = 1024 * 1024

    fun charge(at: Location) = charge(at.path.length)

    fun charge(length: Int) {
        if (remaining == 0 || length > characters) throw ListingLimit()
        remaining--
        characters -= length
    }
}

data class BrowseResult(val entries: List<Entry>, val limited: Boolean, val skipped: Int)

fun Storage.checkAccess() {
    // Opening the directory is sufficient. Avoid enumerating the whole root at login.
    try {
        scan(root) { throw ListingLimit() }
    } catch (_: ListingLimit) {
        return
    }
}
