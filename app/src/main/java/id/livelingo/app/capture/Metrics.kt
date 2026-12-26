package id.livelingo.app.capture

/** Waktu dalam ms sejak sesi dimulai. null = tidak terjadi. */
data class Row(
    val session: Int, val seg: Int, val reason: String, val durationMs: Long,
    val speechStart: Long, val speechEnd: Long, val cut: Long,
    var queueMs: Long? = null, var sttMs: Long? = null, var mtMs: Long? = null,
    var drawn: Long? = null, var status: String = ""
) {
    fun csv(): String = listOf(session, seg, reason, durationMs, speechStart, speechEnd, cut,
        queueMs, sttMs, mtMs, drawn, drawn?.minus(speechEnd), drawn?.minus(speechStart), status)
        .joinToString(",") { it?.toString() ?: "" }
}

object Metrics {
    const val HEADER = "sesi,seg,alasan,durasi_ms,ucap_mulai,ucap_akhir,potong,antre_ms,stt_ms,mt_ms," +
        "tampil,akhir_ke_tampil,mulai_ke_tampil,status"
    private val rows = ArrayList<Row>()
    var session = 0

    @Synchronized fun add(r: Row) {
        rows.add(r)
        if (rows.size > 5000) rows.removeAt(0)
    }

    @Synchronized fun export() = (listOf(HEADER) + rows.map { it.csv() }).joinToString("\n")
}
