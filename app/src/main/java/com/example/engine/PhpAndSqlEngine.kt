package com.example.engine

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.data.LocalSqlDatabaseManager
import com.example.model.CodeLanguage
import com.example.model.DbTable
import com.example.ui.theme.IdeExtendedColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class SqlExecutionResult {
  data class TableResult(val headers: List<String>, val rows: List<List<String>>) : SqlExecutionResult()
  data class MessageResult(val message: String, val updatedDbs: Map<String, Map<String, DbTable>>? = null) : SqlExecutionResult()
  data class ErrorResult(val error: String) : SqlExecutionResult()
}

object PhpAndSqlEngine {

  fun executePhp(
    code: String,
    phpEnabled: Boolean,
    queryParams: Map<String, String> = emptyMap(),
    sqlDbManager: LocalSqlDatabaseManager? = null,
    mysqlRunning: Boolean = true,
    postParams: Map<String, String> = emptyMap(),
  ): String {
    if (!phpEnabled) {
      return """
        <div style="padding:18px;border-radius:12px;background:#2e2417;color:#ffb84d;font-family:system-ui,sans-serif;">
          <b>PHP Engine Nonaktif</b>
          <p style="margin:8px 0 0;">Nyalakan layanan PHP Engine di panel Kontrol Server untuk mengeksekusi skrip PHP.</p>
        </div>
      """.trimIndent()
    }

    val phpBlockRegex = Regex("<\\?php([\\s\\S]*?)\\?>", RegexOption.IGNORE_CASE)
    return phpBlockRegex.replace(code) { match ->
      val block = match.groupValues[1]
      val vars = mutableMapOf<String, String>()
      var connectedDbName = "db_toko"
      val queryResults = mutableMapOf<String, List<Map<String, String>>>()
      val out = StringBuilder()

      // Support $conn = new mysqli(...) or mysqli_connect(...)
      val mysqliRegex =
        Regex("\\$(\\w+)\\s*=\\s*(?:new\\s+mysqli|mysqli_connect)\\s*\\([^,]+,[^,]+,[^,]+,\\s*[\"']([^\"']+)[\"']\\s*\\)\\s*;")
      mysqliRegex.findAll(block).forEach { m ->
        connectedDbName = m.groupValues[2]
      }

      // Support $res = $conn->query("...") or mysqli_query($conn, "...")
      val queryAssignRegex =
        Regex("\\$(\\w+)\\s*=\\s*(?:\\$\\w+->query|mysqli_query)\\s*\\((?:\\s*\\$\\w+\\s*,)?\\s*([\"'])(.*?)\\2\\s*\\)\\s*;")
      queryAssignRegex.findAll(block).forEach { m ->
        val resVar = m.groupValues[1]
        val sql = m.groupValues[3]
        if (mysqlRunning && sqlDbManager != null) {
          val res = sqlDbManager.executeSql(sql, connectedDbName)
          if (res is SqlExecutionResult.TableResult) {
            queryResults[resVar] =
              res.rows.map { row ->
                res.headers.mapIndexed { idx, h -> h to (row.getOrNull(idx) ?: "") }.toMap()
              }
          }
        }
      }

      // Support $_GET['key'] and $_POST['key'] assignments
      val getAssignRegex = Regex("\\$(\\w+)\\s*=\\s*\\\$_(GET|POST|REQUEST)\\s*\\[\\s*[\"']([^\"']+)[\"']\\s*]\\s*;")
      getAssignRegex.findAll(block).forEach { m ->
        val method = m.groupValues[2].uppercase()
        val key = m.groupValues[3]
        vars[m.groupValues[1]] =
          when (method) {
            "POST" -> postParams[key] ?: ""
            "REQUEST" -> postParams[key] ?: queryParams[key] ?: ""
            else -> queryParams[key] ?: ""
          }
      }

      // String and numeric variable assignments
      Regex("\\$([a-zA-Z_]\\w*)\\s*=\\s*([\"'])(.*?)\\2\\s*;").findAll(block).forEach { m ->
        vars[m.groupValues[1]] = m.groupValues[3]
      }
      Regex("\\$([a-zA-Z_]\\w*)\\s*=\\s*(\\d+(?:\\.\\d+)?)\\s*;").findAll(block).forEach { m ->
        vars[m.groupValues[1]] = m.groupValues[2]
      }

      // Handle while ($row = $res->fetch_assoc()) or mysqli_fetch_assoc($res)
      val whileRegex =
        Regex("while\\s*\\(\\s*\\$(\\w+)\\s*=\\s*(?:\\$(\\w+)->fetch_assoc\\(\\)|mysqli_fetch_assoc\\(\\s*\\$(\\w+)\\s*\\))\\s*\\)\\s*\\{([\\s\\S]*?)\\}")
      var remainingBlock =
        whileRegex.replace(block) { wm ->
          val rowVar = wm.groupValues[1]
          val resVar = wm.groupValues[2].ifBlank { wm.groupValues[3] }
          val loopBody = wm.groupValues[4]
          val rows = queryResults[resVar].orEmpty()
          val loopOut = StringBuilder()
          rows.forEach { rowMap ->
            val loopVars = vars.toMutableMap()
            rowMap.forEach { (col, v) -> loopVars["${rowVar}['$col']"] = v; loopVars["${rowVar}[\"$col\"]"] = v }
            loopOut.append(executeStatements(loopBody, loopVars, queryParams, postParams))
          }
          out.append(loopOut)
          ""
        }

      remainingBlock = mysqliRegex.replace(remainingBlock, "")
      remainingBlock = queryAssignRegex.replace(remainingBlock, "")
      out.append(executeStatements(remainingBlock, vars, queryParams, postParams))
      out.toString()
    }
  }

  private fun executeStatements(
    block: String,
    vars: Map<String, String>,
    queryParams: Map<String, String>,
    postParams: Map<String, String>,
  ): String {
    val out = StringBuilder()
    block.split(';').forEach { rawStmt ->
      val stmt = rawStmt.trim()
      if (stmt.isEmpty() || stmt.startsWith("//") || stmt.startsWith("#")) return@forEach

      when {
        Regex("^phpinfo\\s*\\(\\s*\\)$", RegexOption.IGNORE_CASE).matches(stmt) -> {
          out.append(
            """
            <div style="margin-top:16px;padding:14px;border-radius:10px;background:#1e293b;color:#e2e8f0;font-family:monospace;font-size:12px;">
              <b style="color:#7aa2ff;">PHP Engine 8.2 (DroidXAMPP Built-in)</b>
              <hr style="border:none;border-top:1px solid #334155;margin:8px 0;">
              <div>System: Android HTTP Server (127.0.0.1)</div>
              <div>DocumentRoot: /htdocs</div>
              <div>MySQL Engine: 8.0.36-DroidXAMPP (SQLite3 + TCP 3306)</div>
              <div>phpMyAdmin: <a href="/phpmyadmin/" style="color:#3ddc97;">/phpmyadmin/</a></div>
              <div>Timezone: Asia/Jakarta</div>
            </div>
            """.trimIndent()
          )
        }
        Regex("^(echo|print)\\s+", RegexOption.IGNORE_CASE).containsMatchIn(stmt) -> {
          val expr = stmt.replace(Regex("^(echo|print)\\s+", RegexOption.IGNORE_CASE), "")
          val parts = splitConcatExpression(expr)
          parts.forEach { part ->
            val t = part.trim()
            when {
              (t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'")) -> {
                var inner = t.substring(1, t.length - 1)
                if (t.startsWith("\"")) {
                  vars.forEach { (k, v) -> inner = inner.replace("\$$k", v) }
                }
                out.append(inner)
              }
              t.startsWith("\$_GET") -> {
                val key = Regex("\\[\\s*[\"']([^\"']+)[\"']\\s*]").find(t)?.groupValues?.get(1)
                out.append(queryParams[key] ?: "")
              }
              t.startsWith("\$_POST") -> {
                val key = Regex("\\[\\s*[\"']([^\"']+)[\"']\\s*]").find(t)?.groupValues?.get(1)
                out.append(postParams[key] ?: "")
              }
              t.startsWith("\$_REQUEST") -> {
                val key = Regex("\\[\\s*[\"']([^\"']+)[\"']\\s*]").find(t)?.groupValues?.get(1)
                out.append(postParams[key] ?: queryParams[key] ?: "")
              }
              t.startsWith("$") -> {
                out.append(vars[t.substring(1)] ?: "")
              }
              Regex("^date\\s*\\(", RegexOption.IGNORE_CASE).containsMatchIn(t) -> {
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                out.append(fmt)
              }
            }
          }
        }
      }
    }
    return out.toString()
  }

  private fun splitConcatExpression(expr: String): List<String> {
    val parts = mutableListOf<String>()
    val cur = StringBuilder()
    var inSingle = false
    var inDouble = false
    for (ch in expr) {
      when {
        ch == '\'' && !inDouble -> {
          inSingle = !inSingle
          cur.append(ch)
        }
        ch == '"' && !inSingle -> {
          inDouble = !inDouble
          cur.append(ch)
        }
        ch == '.' && !inSingle && !inDouble -> {
          parts.add(cur.toString())
          cur.clear()
        }
        else -> cur.append(ch)
      }
    }
    if (cur.isNotEmpty()) parts.add(cur.toString())
    return parts
  }

  fun highlightSyntax(code: String, lang: CodeLanguage, colors: IdeExtendedColors): AnnotatedString {
    return buildAnnotatedString {
      append(code)
      if (code.isEmpty() || lang == CodeLanguage.PLAIN || code.length > 15_000) {
        return@buildAnnotatedString
      }

      if (lang == CodeLanguage.HTML || lang == CodeLanguage.PHP) {
        Regex("</?[a-zA-Z0-9_-]+|\\/?>|>").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokTag), it.range.first, it.range.last + 1)
        }
        Regex("<!--([\\s\\S]*?)-->").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokComment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
      }

      if (lang == CodeLanguage.JAVASCRIPT || lang == CodeLanguage.PHP) {
        val kwRegex =
          Regex("\\b(const|let|var|function|return|if|else|for|while|echo|print|include|require|class|new|true|false|null|die)\\b")
        kwRegex.findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokKeyword, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
        Regex("\\$[a-zA-Z_][a-zA-Z0-9_]*").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokVar), it.range.first, it.range.last + 1)
        }
      }

      if (lang == CodeLanguage.SQL) {
        val sqlKw =
          Regex(
            "\\b(SELECT|FROM|WHERE|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|TABLE|DATABASE|DROP|SHOW|DATABASES|TABLES|INT|INTEGER|TEXT|VARCHAR|PRIMARY|KEY|AUTOINCREMENT|AUTO_INCREMENT|JOIN|ON|GROUP|BY|ORDER|LIMIT|PRAGMA)\\b",
            RegexOption.IGNORE_CASE,
          )
        sqlKw.findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokKeyword, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
      }

      if (lang == CodeLanguage.CSS) {
        Regex("[.#]?[a-zA-Z0-9_-]+(?=\\s*\\{)").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokAttr, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
        Regex("[a-z-]+(?=\\s*:)").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokVar), it.range.first, it.range.last + 1)
        }
      }

      Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'").findAll(code).forEach {
        addStyle(SpanStyle(color = colors.tokString), it.range.first, it.range.last + 1)
      }
      Regex("\\b\\d+(?:\\.\\d+)?\\b").findAll(code).forEach {
        addStyle(SpanStyle(color = colors.tokNumber), it.range.first, it.range.last + 1)
      }

      if (lang == CodeLanguage.JAVASCRIPT || lang == CodeLanguage.PHP || lang == CodeLanguage.CSS) {
        Regex("/\\*[\\s\\S]*?\\*/").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokComment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
      }
      if (lang == CodeLanguage.JAVASCRIPT || lang == CodeLanguage.PHP) {
        Regex("//[^\\n]*").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokComment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
      }
      if (lang == CodeLanguage.INI_CONF || lang == CodeLanguage.PHP) {
        Regex("(?m)^\\s*[#;][^\\n]*").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokComment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
      }
      if (lang == CodeLanguage.SQL) {
        Regex("--[^\\n]*").findAll(code).forEach {
          addStyle(SpanStyle(color = colors.tokComment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
      }
    }
  }
}
