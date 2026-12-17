package md.alasdair.cute.onlinegame

import java.io.File
import org.json.JSONObject

/**
 * One encrypted singleton record in no-backup storage. A missing file is confirmed absence; a
 * damaged file throws and is never overwritten or deleted by a read or a save.
 */
abstract class SecureJsonRecord<T : Any>(file: File, alias: String, private val noun: String) {
    private val record = SecureRecordFile(file, alias)

    @Synchronized
    open fun load(): T? {
        val json = record.read() ?: return null
        return decode(json).also(::validate)
    }

    @Synchronized
    open fun save(value: T) {
        val existing = load() // Never replace an unreadable record.
        checkCanSave(existing, value)
        validate(value)
        record.write(encode(value))
        check(load() == value) { "$noun was not committed" }
    }

    @Synchronized
    open fun clearMatching(value: T) {
        val existing = load() ?: return
        check(existing == value) { "Another $noun is saved" }
        delete()
    }

    @Synchronized
    open fun clearAll() {
        delete()
    }

    private fun delete() {
        record.delete()
        check(load() == null) { "$noun was not cleared" }
    }

    protected abstract fun decode(json: JSONObject): T

    protected abstract fun encode(value: T): JSONObject

    protected abstract fun validate(value: T)

    protected open fun checkCanSave(existing: T?, value: T) = Unit
}
