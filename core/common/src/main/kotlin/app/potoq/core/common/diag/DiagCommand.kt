package app.potoq.core.common.diag

/**
 * 디버그 adb 명령(ADR-0012, ARCHITECTURE 13.3). 구현은 각 모듈 **`src/debug`** 에서 Hilt `@IntoSet`.
 * 벤치마크·릴리스에 구현이 있으면 빌드가 실패한다(verifyNetworkIsolation).
 *
 *   adb -s <기기> shell am broadcast -a app.potoq.debug.DIAG -p com.ouor.potoq.debug --es cmd '<name> <args…>'
 *   (scripts/dev/potoq.ps1 이 감싼다)
 */
interface DiagCommand {
    /** 첫 낱말. 예: "search", "download". 같은 이름이 둘이면 수신기가 시작할 때 실패한다. */
    val name: String

    /** `help` 에 나오는 한 줄. 예: "search \"<q>\" [--k 20]". */
    val usage: String

    /**
     * [args] 는 이름을 뺀 나머지, 셸처럼 따옴표를 푼 낱말들([DiagArgs.split]).
     * 결과 한 줄(`ok …` / `err …`)을 돌려준다. 긴 출력은 `PotoqLog.i("Diag")` 로 logcat `Potoq/Diag` 에.
     * 수신기는 10 s 안에 답해야 하므로 긴 작업은 시작만 하고 돌아온다.
     */
    suspend fun run(args: List<String>): String
}

/** `state` 명령의 한 단락. 각 담당이 자기 줄을 `@IntoSet` 으로 더한다(디버그 전용). */
interface DiagStateSection {
    val title: String
    suspend fun lines(): List<String>
}

/** 명령 줄 낱말 나누기와 `--key value` 읽기. */
object DiagArgs {
    /** 공백으로 나누고 '…'·"…" 안의 공백은 지킨다. "…" 안에서 \" \\ 를 푼다. */
    fun split(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var inToken = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quote == null && c.isWhitespace() -> {
                    if (inToken) out += cur.toString()
                    cur.clear(); inToken = false
                }
                quote == null && (c == '"' || c == '\'') -> { quote = c; inToken = true }
                quote != null && c == quote -> quote = null
                quote == '"' && c == '\\' && i + 1 < line.length && line[i + 1] in "\"\\" -> { cur.append(line[i + 1]); i++ }
                else -> { cur.append(c); inToken = true }
            }
            i++
        }
        require(quote == null) { "unclosed quote" }
        if (inToken) out += cur.toString()
        return out
    }

    /** `--name value` 의 값. 없으면 null. */
    fun option(args: List<String>, name: String): String? {
        val i = args.indexOf("--$name")
        return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
    }

    /** `--name` 이 있는가. */
    fun flag(args: List<String>, name: String): Boolean = "--$name" in args

    /** 옵션(`--x` 와 그 값)을 뺀 위치 인자. [valued] 는 값을 갖는 옵션 이름. */
    fun positional(args: List<String>, valued: Set<String> = emptySet()): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            val a = args[i]
            if (a.startsWith("--") && a.length > 2) {
                if (a.removePrefix("--") in valued) i++
            } else {
                out += a
            }
            i++
        }
        return out
    }
}
