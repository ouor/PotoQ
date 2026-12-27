package app.potoq.core.database

import java.io.File

/** 내보낸 스키마의 CREATE 문(테이블·색인)과 setupQueries. */
internal fun exportedSchemaSql(): List<String> {
    val json = File("schemas/app.potoq.core.database.PotoqDatabase/2.json").readText()
    val token = Regex(""""(tableName|createSql)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    var table = ""
    val out = ArrayList<String>()
    for (m in token.findAll(json)) {
        val v = unescape(m.groupValues[2])
        if (m.groupValues[1] == "tableName") table = v else out += v.replace("\${TABLE_NAME}", table)
    }
    return out
}

private fun unescape(s: String): String =
    Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.length == 5 -> e.substring(1).toInt(16).toChar().toString()
            e == "n" -> "\n"
            e == "t" -> "\t"
            else -> e
        }
    }
