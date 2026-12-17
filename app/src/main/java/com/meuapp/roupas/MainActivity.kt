package com.meuapp.roupas

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MainActivity : Activity() {

    private lateinit var input: EditText
    private lateinit var btnBaixar: Button
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    @Volatile private var rodando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        montarTela()
    }

    // ---------- TELA ----------

    private fun montarTela() {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val mp = LinearLayout.LayoutParams.MATCH_PARENT
        val wc = LinearLayout.LayoutParams.WRAP_CONTENT

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(px(16), px(40), px(16), px(16))
        }

        val titulo = TextView(this).apply {
            text = "Baixador de Roupas Roblox"
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(titulo)

        input = EditText(this).apply {
            hint = "Cole os links do catálogo, um por linha"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP
            minLines = 6
            maxLines = 8
            setPadding(px(12), px(12), px(12), px(12))
        }
        root.addView(input, LinearLayout.LayoutParams(mp, wc).apply { topMargin = px(12) })

        val linhaBotoes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnBaixar = Button(this).apply {
            text = "Baixar tudo"
            setOnClickListener { iniciar() }
        }
        val btnLimpar = Button(this).apply {
            text = "Limpar"
            setOnClickListener { if (!rodando) { input.setText(""); logView.text = ""; status.text = "" } }
        }
        linhaBotoes.addView(btnBaixar, LinearLayout.LayoutParams(0, wc, 2f))
        linhaBotoes.addView(btnLimpar, LinearLayout.LayoutParams(0, wc, 1f))
        root.addView(linhaBotoes, LinearLayout.LayoutParams(mp, wc).apply { topMargin = px(8) })

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#7CFC9A"))
            textSize = 16f
        }
        root.addView(status, LinearLayout.LayoutParams(mp, wc).apply { topMargin = px(8) })

        logView = TextView(this).apply {
            setTextColor(Color.parseColor("#DDDDDD"))
            textSize = 14f
            setTextIsSelectable(true)
        }
        logScroll = ScrollView(this).apply { addView(logView) }
        root.addView(logScroll, LinearLayout.LayoutParams(mp, 0, 1f).apply { topMargin = px(8) })

        setContentView(root)
    }

    private fun log(msg: String) = runOnUiThread {
        logView.append(msg + "\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setStatus(msg: String) = runOnUiThread { status.text = msg }

    // ---------- LINKS ----------

    private fun lerLinks(texto: String): List<Pair<String, String>> {
        val regex = Regex("""roblox\.com/(?:[A-Za-z-]+/)?(?:catalog|library)/(\d+)(?:/([^\s/?#]+))?""")
        val mapa = LinkedHashMap<String, String>()
        for (linha in texto.lines()) {
            val l = linha.trim()
            if (l.isEmpty()) continue
            val m = regex.find(l)
            if (m != null) {
                val id = m.groupValues[1]
                val slug = m.groupValues[2].replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
                if (!mapa.containsKey(id)) mapa[id] = slug
            } else if (l.all { it.isDigit() }) {
                if (!mapa.containsKey(l)) mapa[l] = ""
            } else {
                log("? Link não reconhecido: ${l.take(60)}")
            }
        }
        return mapa.map { Pair(it.key, it.value) }
    }

    // ---------- PROCESSO PRINCIPAL ----------

    private fun iniciar() {
        if (rodando) return
        logView.text = ""
        val itens = lerLinks(input.text.toString())
        if (itens.isEmpty()) {
            log("Nenhum link válido encontrado.")
            return
        }
        rodando = true
        btnBaixar.isEnabled = false
        Thread {
            try {
                processar(itens)
            } catch (e: Exception) {
                log("Erro geral: ${e.message}")
            }
            runOnUiThread {
                rodando = false
                btnBaixar.isEnabled = true
            }
        }.start()
    }

    private fun processar(itens: List<Pair<String, String>>) {
        val lote = "lote-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var zip: ZipOutputStream? = null
        var ok = 0
        var falhas = 0
        try {
            for ((i, item) in itens.withIndex()) {
                val id = item.first
                val slug = item.second
                setStatus("Baixando ${i + 1} de ${itens.size}...")
                try {
                    val png = baixarTemplate(id)
                    val nome = if (slug.isNotEmpty()) "$id-$slug.png" else "$id.png"

                    if (zip == null) {
                        val zipUri = criarArquivoDownloads("$lote.zip", "application/zip", "RobloxRoupas")
                            ?: throw Exception("não consegui criar o zip em Downloads")
                        val saida = contentResolver.openOutputStream(zipUri)
                            ?: throw Exception("não consegui abrir o zip")
                        zip = ZipOutputStream(BufferedOutputStream(saida))
                    }
                    zip.putNextEntry(ZipEntry(nome))
                    zip.write(png)
                    zip.closeEntry()

                    salvarArquivo(nome, png, "image/png", "RobloxRoupas/$lote")
                    ok++
                    log("✓ $nome")
                } catch (e: Exception) {
                    falhas++
                    log("✗ $id: ${e.message}")
                }
                Thread.sleep(400)
            }
        } finally {
            try { zip?.close() } catch (_: Exception) {}
        }
        setStatus("Pronto: $ok baixadas, $falhas com erro")
        if (ok > 0) {
            log("")
            log("Salvo em Downloads > RobloxRoupas")
            log("Pasta: $lote (imagens) e $lote.zip (tudo junto)")
        }
    }

    // ---------- REDE ----------

    private fun baixarTemplate(id: String): ByteArray {
        val primeiro = pegarAsset(id)
        if (ehPng(primeiro)) return primeiro

        val texto = String(primeiro, Charsets.ISO_8859_1)
        val m = Regex("""(?:asset/\?id=|rbxassetid://|assetid=)(\d+)""", RegexOption.IGNORE_CASE).find(texto)
            ?: throw Exception("não achei a imagem dentro do item (talvez não seja camisa ou calça)")
        val imagem = pegarAsset(m.groupValues[1])
        if (!ehPng(imagem)) throw Exception("o arquivo baixado não é uma imagem PNG")
        return imagem
    }

    private fun pegarAsset(id: String): ByteArray {
        var erro = ""
        try {
            val json = JSONObject(String(httpGet("https://assetdelivery.roblox.com/v2/assetId/$id"), Charsets.UTF_8))
            val locais = json.optJSONArray("locations")
            if (locais != null && locais.length() > 0) {
                return httpGet(locais.getJSONObject(0).getString("location"))
            }
            erro = json.optJSONArray("errors")?.optJSONObject(0)?.optString("message") ?: "sem localização"
        } catch (e: Exception) {
            erro = e.message ?: "erro"
        }
        try {
            return httpGet("https://assetdelivery.roblox.com/v1/asset/?id=$id")
        } catch (e: Exception) {
            throw Exception("Roblox recusou ($erro / ${e.message})")
        }
    }

    private fun httpGet(url: String): ByteArray {
        var tentativas = 0
        while (true) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
            )
            try {
                val codigo = c.responseCode
                if (codigo == 429 && tentativas < 2) {
                    tentativas++
                    Thread.sleep(2500)
                    continue
                }
                if (codigo != 200) throw Exception("HTTP $codigo")
                return c.inputStream.use { it.readBytes() }
            } finally {
                c.disconnect()
            }
        }
    }

    private fun ehPng(b: ByteArray): Boolean =
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() &&
            b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()

    // ---------- SALVAR EM DOWNLOADS ----------

    private fun criarArquivoDownloads(nome: String, mime: String, pasta: String): Uri? {
        val valores = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nome)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$pasta")
        }
        return contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores)
    }

    private fun salvarArquivo(nome: String, dados: ByteArray, mime: String, pasta: String) {
        val uri = criarArquivoDownloads(nome, mime, pasta)
            ?: throw Exception("não consegui salvar $nome")
        contentResolver.openOutputStream(uri)?.use { it.write(dados) }
    }
}
