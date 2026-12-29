package com.tufein.valkyr.data.state

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** A list handed to *Import a list* by another screen (the missing games of a DAT check). */
data class ListImportRequest(val titles: List<String>, val consoleId: String?)

@Singleton
class PendingListImport @Inject constructor() {
    private val request = AtomicReference<ListImportRequest?>(null)

    fun submit(request: ListImportRequest) { this.request.set(request) }

    /** The waiting list, once (an atomic take, so two callers never both get it). */
    fun consume(): ListImportRequest? = request.getAndSet(null)
}
