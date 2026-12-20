package com.roundreader.watch.wifi

import com.roundreader.watch.data.BookDao
import com.roundreader.watch.data.BookEntity
import com.roundreader.watch.data.BookRepository
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

class WifiTransferServer(
    port: Int,
    private val repository: BookRepository,
    private val bookDao: BookDao,
    private val onBookImported: (BookEntity) -> Unit
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        return when {
            session.method == Method.GET && session.uri == "/" -> {
                newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", UPLOAD_HTML)
            }
            session.method == Method.GET && session.uri == "/api/books" -> {
                val books = runBlocking { bookDao.getAllBooksOnce() }
                val arr = JSONArray()
                for (b in books) {
                    arr.put(
                        JSONObject().apply {
                            put("title", b.title)
                            put("author", b.author)
                            put("folder", b.folderName)
                            put("progress", b.progressPercent)
                        }
                    )
                }
                newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", arr.toString())
            }
            session.method == Method.POST && session.uri == "/upload" -> {
                handleUpload(session)
            }
            else -> {
                newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
            }
        }
    }

    private fun handleUpload(session: IHTTPSession): Response {
        return try {
            val files = mutableMapOf<String, String>()
            session.parseBody(files)

            val folder = session.parms["folder"]?.takeIf { it.isNotBlank() } ?: "Books"
            val originalName = session.parms["file"] ?: "book.epub"
            val tempFilePath = files["file"]
                ?: return jsonError(Response.Status.BAD_REQUEST, "未收到文件")

            val tempFile = File(tempFilePath)
            if (!tempFile.exists()) {
                return jsonError(Response.Status.BAD_REQUEST, "临时文件不存在")
            }

            val (destFile, safeFolder) = repository.resolveUploadTargetFile(originalName, folder)
            tempFile.copyTo(destFile, overwrite = true)

            val result = runBlocking {
                repository.importLocalFile(destFile, safeFolder)
            }

            result.fold(
                onSuccess = { book ->
                    onBookImported(book)
                    val json = JSONObject().apply {
                        put("ok", true)
                        put("title", book.title)
                        put("author", book.author)
                        put("folder", book.folderName)
                    }
                    newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", json.toString())
                },
                onFailure = { err ->
                    runCatching { destFile.delete() }
                    jsonError(Response.Status.INTERNAL_ERROR, "EPUB 解析失败: ${err.message}")
                }
            )
        } catch (e: Exception) {
            jsonError(Response.Status.INTERNAL_ERROR, "上传失败: ${e.message}")
        }
    }

    private fun jsonError(status: Response.Status, message: String): Response {
        val json = JSONObject().apply {
            put("ok", false)
            put("error", message)
        }
        return newFixedLengthResponse(status, "application/json; charset=utf-8", json.toString())
    }

    companion object {
        fun getLocalIpv4Address(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (addr in intf.inetAddresses) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val host = addr.hostAddress
                            if (!host.isNullOrBlank() && !host.startsWith("127.")) {
                                return host
                            }
                        }
                    }
                }
                null
            }.getOrNull()
        }

        private val UPLOAD_HTML = """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>圆屏阅读 - Wi-Fi 传书</title>
              <style>
                :root {
                  --bg: #0b0d11;
                  --card: #13171f;
                  --border: #252c38;
                  --text: #e6e2d8;
                  --muted: #8a909a;
                  --amber: #b89f7a;
                  --cyan: #6b8e9b;
                }
                * { box-sizing: border-box; }
                body {
                  margin: 0; padding: 24px 16px;
                  background: var(--bg); color: var(--text);
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  display: flex; justify-content: center;
                }
                .wrap { width: 100%; max-width: 540px; }
                h1 { font-size: 20px; margin: 0 0 6px; font-weight: 600; }
                .sub { color: var(--muted); font-size: 13px; margin-bottom: 20px; }
                .card {
                  background: var(--card); border: 1px solid var(--border);
                  border-radius: 16px; padding: 18px; margin-bottom: 16px;
                }
                label { display: block; font-size: 12px; color: var(--muted); margin-bottom: 6px; }
                input[type=text] {
                  width: 100%; padding: 10px 12px; border-radius: 10px;
                  border: 1px solid var(--border); background: #0d1016; color: var(--text);
                  font-size: 14px; outline: none; margin-bottom: 14px;
                }
                input[type=text]:focus { border-color: var(--cyan); }
                .drop {
                  border: 1.5px dashed var(--border); border-radius: 14px;
                  padding: 32px 16px; text-align: center; cursor: pointer;
                  transition: border-color .2s, background .2s;
                }
                .drop.over { border-color: var(--amber); background: rgba(184,159,122,0.08); }
                .drop strong { color: var(--amber); }
                .btn {
                  display: inline-block; margin-top: 10px; padding: 8px 18px;
                  border-radius: 999px; background: var(--amber); color: #0b0d11;
                  font-size: 13px; font-weight: 600; border: none; cursor: pointer;
                }
                #status { margin-top: 12px; font-size: 13px; color: var(--cyan); min-height: 20px; }
                .book-item {
                  display: flex; justify-content: space-between; align-items: center;
                  padding: 10px 0; border-bottom: 1px solid var(--border); font-size: 13px;
                }
                .book-item:last-child { border-bottom: none; }
                .book-meta { color: var(--muted); font-size: 12px; }
              </style>
            </head>
            <body>
              <div class="wrap">
                <h1>圆屏阅读 · Wi-Fi 传书</h1>
                <div class="sub">将 .epub 电子书拖拽或选择上传至手表，自动解析入库</div>

                <div class="card">
                  <label for="folder">接收文件夹（手表内部存储子目录）</label>
                  <input id="folder" type="text" value="Books" placeholder="例如：Books / 科幻 / 文学" />
                  <div id="drop" class="drop">
                    <div>拖拽 <strong>.epub</strong> 文件到这里</div>
                    <button class="btn" type="button" onclick="document.getElementById('fileInput').click()">选择 EPUB 文件</button>
                    <input id="fileInput" type="file" accept=".epub" multiple style="display:none" />
                  </div>
                  <div id="status"></div>
                </div>

                <div class="card">
                  <label>手表书架现有书籍</label>
                  <div id="bookList" class="book-meta">加载中...</div>
                </div>
              </div>

              <script>
                const drop = document.getElementById('drop');
                const fileInput = document.getElementById('fileInput');
                const statusEl = document.getElementById('status');
                const folderEl = document.getElementById('folder');
                const bookListEl = document.getElementById('bookList');

                async function loadBooks() {
                  try {
                    const res = await fetch('/api/books');
                    const books = await res.json();
                    if (!books.length) {
                      bookListEl.innerHTML = '<div class="book-meta">暂无电子书</div>';
                      return;
                    }
                    bookListEl.innerHTML = books.map(b =>
                      `<div class="book-item">
                        <div><div>${'$'}{escapeHtml(b.title)}</div><div class="book-meta">${'$'}{escapeHtml(b.author)} · ${'$'}{escapeHtml(b.folder)}</div></div>
                        <div class="book-meta">${'$'}{b.progress}%</div>
                      </div>`
                    ).join('');
                  } catch (e) {
                    bookListEl.innerHTML = '<div class="book-meta">无法获取书架列表</div>';
                  }
                }

                function escapeHtml(s) {
                  return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
                }

                async function uploadFiles(fileList) {
                  const files = Array.from(fileList).filter(f => f.name.toLowerCase().endsWith('.epub'));
                  if (!files.length) {
                    statusEl.textContent = '请选择 .epub 格式的电子书文件';
                    return;
                  }
                  const folder = folderEl.value.trim() || 'Books';
                  for (let i = 0; i < files.length; i++) {
                    const f = files[i];
                    statusEl.textContent = `正在上传 (${'$'}{i + 1}/${'$'}{files.length}): ${'$'}{f.name}...`;
                    const form = new FormData();
                    form.append('folder', folder);
                    form.append('file', f, f.name);
                    try {
                      const res = await fetch('/upload', { method: 'POST', body: form });
                      const data = await res.json();
                      if (!data.ok) {
                        statusEl.textContent = `失败: ${'$'}{data.error || '未知错误'}`;
                        return;
                      }
                    } catch (err) {
                      statusEl.textContent = `网络错误: ${'$'}{err.message}`;
                      return;
                    }
                  }
                  statusEl.textContent = `已成功导入 ${'$'}{files.length} 本电子书到 [${'$'}{folder}]`;
                  loadBooks();
                }

                drop.addEventListener('dragover', e => { e.preventDefault(); drop.classList.add('over'); });
                drop.addEventListener('dragleave', () => drop.classList.remove('over'));
                drop.addEventListener('drop', e => {
                  e.preventDefault();
                  drop.classList.remove('over');
                  uploadFiles(e.dataTransfer.files);
                });
                fileInput.addEventListener('change', e => uploadFiles(e.target.files));
                loadBooks();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
