package io.legado.core

import io.legado.core.data.entities.Book
import io.legado.core.data.entities.BookChapter
import io.legado.core.data.entities.BookSource
import io.legado.core.data.entities.rule.ContentRule
import io.legado.core.data.entities.rule.SearchRule
import io.legado.core.data.entities.rule.TocRule
import io.legado.core.model.analyzeRule.AnalyzeRule
import io.legado.core.model.analyzeRule.AnalyzeUrl
import io.legado.core.model.analyzeRule.RuleData
import io.legado.core.model.webBook.BookChapterList
import io.legado.core.model.webBook.BookContent
import io.legado.core.model.webBook.BookList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LegadoEngineTest {

    private val sampleSourceJson = """
        [
          {
            "bookSourceName": "测试书源",
            "bookSourceUrl": "https://example.com",
            "bookSourceType": 0,
            "enabled": true,
            "searchUrl": "https://example.com/search?key={{key}}&page={{page}}",
            "ruleSearch": {
              "bookList": ".book-item",
              "name": "h3.title@text",
              "author": ".author@text",
              "bookUrl": "a.title-link@href",
              "intro": ".desc@text"
            },
            "ruleBookInfo": {
              "name": "h1.book-title@text",
              "author": ".book-author@text",
              "intro": ".book-intro@text",
              "coverUrl": ".book-cover img@src"
            },
            "ruleToc": {
              "chapterList": ".chapter-list li a",
              "chapterName": "text",
              "chapterUrl": "href"
            },
            "ruleContent": {
              "content": "#chapter-content@html"
            }
          }
        ]
    """.trimIndent()

    @Test
    fun testLoadSources() {
        val engine = LegadoEngine()
        val sources = engine.loadSources(sampleSourceJson)
        assertEquals(1, sources.size)

        val source = sources[0]
        assertEquals("测试书源", source.bookSourceName)
        assertEquals("https://example.com", source.bookSourceUrl)
        assertTrue(source.enabled)
        assertEquals("https://example.com/search?key={{key}}&page={{page}}", source.searchUrl)

        val searchRule = source.getSearchRule()
        assertEquals(".book-item", searchRule.bookList)
        assertEquals("h3.title@text", searchRule.name)
    }

    @Test
    fun testAnalyzeUrl() {
        val analyzeUrl = AnalyzeUrl(
            mUrl = "https://example.com/search?key={{key}}&page={{page}}",
            key = "斗破苍穹",
            page = 2,
            baseUrl = "https://example.com"
        )
        val url = analyzeUrl.url
        assertTrue(url.contains("key=%E6%96%97%E7%A0%B4%E8%8B%8D%E7%A9%B9") || url.contains("key=斗破苍穹"))
        assertTrue(url.contains("page=2"))
    }

    @Test
    fun testAnalyzeHtmlRule() {
        val html = """
            <html>
            <body>
                <div class="book-item">
                    <a class="title-link" href="/book/123">
                        <h3 class="title">  修真聊天群  </h3>
                    </a>
                    <span class="author">圣骑士的传说</span>
                    <p class="desc">某天宋书航意外加入了一个修真聊天群...</p>
                </div>
            </body>
            </html>
        """.trimIndent()

        val rule = AnalyzeRule()
        rule.setContent(html)

        val title = rule.getString(".book-item h3.title@text")
        assertEquals("修真聊天群", title.trim())

        val author = rule.getString(".book-item .author@text")
        assertEquals("圣骑士的传说", author.trim())

        val link = rule.getString(".book-item a.title-link@href")
        assertEquals("/book/123", link.trim())
    }

    @Test
    fun testAnalyzeJsonRule() {
        val json = """
            {
                "status": 0,
                "data": [
                    {
                        "id": 1001,
                        "title": "诡秘之主",
                        "author": "爱潜水的乌贼",
                        "tags": ["玄幻", "蒸汽朋克"]
                    }
                ]
            }
        """.trimIndent()

        val rule = AnalyzeRule()
        rule.setContent(json)

        val name = rule.getString("$.data[0].title")
        assertEquals("诡秘之主", name)

        val author = rule.getString("$.data[0].author")
        assertEquals("爱潜水的乌贼", author)
    }

    @Test
    fun testJsEvaluationInRule() {
        val html = """
            <div id="content">Hello Legado</div>
        """.trimIndent()

        val rule = AnalyzeRule()
        rule.setContent(html)

        val result = rule.getString("#content@text@js:result + ' from JVM'")
        assertEquals("Hello Legado from JVM", result)
    }

    @Test
    fun testBookListParsing() = runBlocking {
        val source = BookSource(
            bookSourceName = "测试",
            bookSourceUrl = "https://example.com"
        )
        source.ruleSearch = SearchRule(
            bookList = ".item",
            name = ".title@text",
            author = ".author@text",
            bookUrl = "a@href"
        )

        val html = """
            <div class="list">
                <div class="item">
                    <a href="https://example.com/b1"><span class="title">第一本书</span></a>
                    <span class="author">作者A</span>
                </div>
                <div class="item">
                    <a href="https://example.com/b2"><span class="title">第二本书</span></a>
                    <span class="author">作者B</span>
                </div>
            </div>
        """.trimIndent()

        val list = BookList.analyzeBookList(
            bookSource = source,
            ruleData = RuleData(),
            analyzeUrl = AnalyzeUrl("https://example.com"),
            baseUrl = "https://example.com",
            body = html,
            isSearch = true
        )

        assertEquals(2, list.size)
        assertEquals("第一本书", list[0].name)
        assertEquals("作者A", list[0].author)
        assertEquals("https://example.com/b1", list[0].bookUrl)
        assertEquals("第二本书", list[1].name)
        assertEquals("作者B", list[1].author)
    }

    @Test
    fun testChapterListParsing() = runBlocking {
        val source = BookSource(
            bookSourceName = "测试",
            bookSourceUrl = "https://example.com"
        )
        source.ruleToc = TocRule(
            chapterList = "ul.chapters li a",
            chapterName = "text",
            chapterUrl = "href"
        )

        val html = """
            <html><body>
            <ul class="chapters">
                <li><a href="/ch/1">第1章 起点</a></li>
                <li><a href="/ch/2">第2章 冒险</a></li>
            </ul>
            </body></html>
        """.trimIndent()

        val book = Book(name = "测试书", bookUrl = "https://example.com/book/1")
        val chapters = BookChapterList.analyzeChapterList(
            bookSource = source,
            book = book,
            baseUrl = "https://example.com/book/1",
            redirectUrl = "https://example.com/book/1",
            body = html
        )

        assertEquals(2, chapters.size)
        assertEquals("第1章 起点", chapters[0].title)
        assertEquals("/ch/1", chapters[0].url)
        assertEquals("https://example.com/ch/1", chapters[0].getAbsoluteURL())
        assertEquals(0, chapters[0].index)
        assertEquals("第2章 冒险", chapters[1].title)
        assertEquals("/ch/2", chapters[1].url)
        assertEquals("https://example.com/ch/2", chapters[1].getAbsoluteURL())
        assertEquals(1, chapters[1].index)
    }

    @Test
    fun testContentParsing() = runBlocking {
        val source = BookSource(
            bookSourceName = "测试",
            bookSourceUrl = "https://example.com"
        )
        source.ruleContent = ContentRule(
            content = "#content@textNodes"
        )

        val html = """
            <html><body>
            <h1>第1章</h1>
            <div id="content">
                夜色沉沉，群星隐退。<br/>
                少年握紧手中的剑。
            </div>
            </body></html>
        """.trimIndent()

        val book = Book(name = "测试书", bookUrl = "https://example.com/book/1")
        val chapter = BookChapter(title = "第1章", url = "https://example.com/ch/1")

        val content = BookContent.analyzeContent(
            bookSource = source,
            book = book,
            bookChapter = chapter,
            baseUrl = "https://example.com/ch/1",
            redirectUrl = "https://example.com/ch/1",
            body = html,
            nextChapterUrl = null
        )

        assertTrue(content.contains("夜色沉沉"))
        assertTrue(content.contains("少年握紧手中的剑"))
    }
}
