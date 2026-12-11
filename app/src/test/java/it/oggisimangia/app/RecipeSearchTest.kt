package it.oggisimangia.app

import org.junit.Assert.*
import org.junit.Test

class RecipeSearchTest {
    @org.junit.After fun resetSources() { RecipeSources.configure(RecipeSources.defaults) }
    private fun item(title: String, url: String, rating: Double? = null, count: Int? = null) =
        WebRecipe(title, "", url, "Fonte", rating = rating, feedbackCount = count,
            ingredients = if (title.contains("zucchine", true)) "100 g pasta\n200 g zucchine" else "100 g cioccolato")

    @Test fun allElevenSourcesAreAllowedButNotHostedBlogsOrLookalikes() {
        assertEquals(11, RecipeSources.sites.size)
        RecipeSources.sites.values.forEach { assertTrue(RecipeSources.trusted("https://www.$it/ricetta/test")) }
        assertTrue(RecipeSources.trusted("https://ricette.giallozafferano.it/Pasta.html"))
        assertFalse(RecipeSources.trusted("https://blog.giallozafferano.it/autore/pasta"))
        assertFalse(RecipeSources.trusted("https://giallozafferano.it.example.org/"))
        assertFalse(RecipeSources.trusted("http://www.misya.info/ricetta/"))
    }
    @Test fun priorityNeverResurrectsIrrelevantGialloRecipes() {
        val relevant = item("Pasta zucchine", "https://www.misya.info/ricetta/pasta.htm", 5.0, 500)
        val giallo = item("Pasta zucchine", "https://ricette.giallozafferano.it/Pasta.html", 4.0, 100)
        val unrelated = item("Torta cioccolato", "https://ricette.giallozafferano.it/Torta.html",5.0,10000)
        val result = RecipeRanking.order(listOf(relevant, unrelated, giallo), "zucchine")
        assertEquals(listOf(relevant, giallo), result)
    }
    @Test fun manyPositiveVotesOutrankOnePerfectVoteAndMissingRatingsStayUnknown() {
        val few = item("Pasta zucchine", "https://ricetta.it/pasta-a", 5.0, 1)
        val many = item("Pasta zucchine", "https://ricetta.it/pasta-b",4.8,400)
        val unknown = item("Pasta zucchine", "https://ricetta.it/pasta-c")
        assertEquals(listOf(many,few,unknown), RecipeRanking.order(listOf(unknown,few,many),"zucchine"))
        assertEquals(-1.0, RecipeRanking.confidence(5.0,null),0.0)
    }
    @Test fun commaTerminatedQueryAlsoWorksWithOneIngredient() {
        assertEquals(listOf("polenta", "ricetta polenta"), RecipeSearchQueries.variants("polenta"))
        assertEquals(listOf("lenticchie", "lenticchie pomodori", "lenticchie, pomodori", "ricetta lenticchie"),
            RecipeSearchQueries.variants("lenticchie; pomodori"))
        assertEquals(listOf("polenta", "ricetta polenta"), RecipeSearchQueries.variants("polenta,"))
        assertTrue(RecipeSearchQueries.bing("misya.info", "polenta").contains("polenta"))
        assertTrue(RecipeSearchQueries.editorial("GialloZafferano", "polenta").contains("polenta"))
        assertTrue(RecipeValidation.containsEvery("200 g polenta\n250 ml acqua", "polenta,"))
        assertTrue(RecipeValidation.containsEvery("200 g polenta\n250 ml acqua", "polenta"))
    }

    @Test fun everySiteGetsVerificationTurnsEvenWhenFirstSiteHasManyCandidates() {
        val giallo = listOf("g1","g2","g3","g4","g5")
        val benedetta = listOf("b1","b2")
        val misya = listOf("m1","m2","m3")
        assertEquals(listOf("g1","b1","m1","g2","b2","m2","g3","m3","g4","g5"),
            RecipeDiscovery.roundRobin(listOf(giallo, benedetta, misya)))
    }

    @Test fun searchIndexCandidatesAreShownButNeverClaimedAsIngredientVerified() {
        RecipeSources.configure(linkedMapOf("Misya" to "misya.info", "Sale&Pepe" to "salepepe.it"))
        val xml = """<rss><channel>
            <item><title>Pasta con le melanzane - Ricetta di Misya</title>
            <link>https://www.misya.info/ricetta/pasta-con-le-melanzane.htm</link></item>
            <item><title>Guida impasto</title>
            <link>https://www.example.org/guida</link></item>
            </channel></rss>"""
        val hits = RecipeDiscovery.candidates(xml,"Misya","misya.info")
        assertEquals(1, hits.size)
        assertEquals("Pasta con le melanzane", hits[0].title)
        val provisional = WebRecipe(hits[0].title,"",hits[0].url,"Misya",verified=false)
        val confirmed = WebRecipe("Barchette di melanzane", "",
            "https://www.salepepe.it/ricette/barchette-melanzane-pomodoro/",
            "Sale&Pepe", ingredients="300 g melanzane\n2 pomodori", verified=true)
        val impossible = confirmed.copy(url="https://www.salepepe.it/ricette/senza-pomodoro/",
            ingredients="300 g melanzane\n100 g zucchine")
        val result = RecipeRanking.order(listOf(impossible,confirmed,provisional),
            "melanzane, pomodoro")
        assertEquals(listOf(confirmed,provisional),result)
        assertTrue(result[0].verified)
        assertFalse(result[1].verified)
    }

    @Test fun sourceSearchNoLongerRequiresTheLiteralWordRicetta() {
        val url=RecipeSearchQueries.bing("misya.info","melanzane pomodoro")
        assertTrue(url.contains("site%3Amisya.info"))
        assertFalse(url.contains("ricetta+melanzane"))
    }

    @Test fun searchCanReadRssOrHtmlResultsWithoutTrustingOtherDomains() {
        val rss = """<rss><channel><item><link>https://www.misya.info/ricetta/polenta.htm</link></item></channel></rss>"""
        assertEquals(listOf("https://www.misya.info/ricetta/polenta.htm"),
            RecipeDiscovery.searchLinks(rss, "misya.info"))
        val html = """<ul id="b_results"><li class="b_algo"><h2>
            <a href="https://www.misya.info/ricetta/polenta.htm">Polenta</a>
            </h2></li><li class="b_algo"><h2>
            <a href="https://www.bad-example.org/ricetta/polenta">Non fidarsi</a>
            </h2></li></ul>"""
        assertEquals(listOf("https://www.misya.info/ricetta/polenta.htm"),
            RecipeDiscovery.searchLinks(html, "misya.info"))
    }

    @Test fun rssKeepsOnlyTheQueriedSource() {
        val xml = """<rss><channel><item><link>https://www.misya.info/ricetta/pasta.htm</link></item>
            <item><link>https://www.cookaround.com/ricetta/pasta.html</link></item>
            <item><link>https://blog.giallozafferano.it/x/pasta</link></item></channel></rss>"""
        assertEquals(listOf("https://www.misya.info/ricetta/pasta.htm"), RecipeDiscovery.rssLinks(xml,"misya.info"))
    }
    @Test fun structuredRecipeProvidesNormalizedRatingVoteCountAndIngredients() {
        val html = """<script type="application/ld+json">{"@graph":[{"@type":"Recipe",
            "name":"Pasta verde", "recipeIngredient":["200 g zucchine","100 g pasta"],
            "recipeInstructions":["Cuocere la pasta e unire le zucchine."], "recipeCategory":"Primi piatti",
            "totalTime":"PT25M", "aggregateRating":{"ratingValue":9,"worstRating":1,"bestRating":10,"ratingCount":120}}]}</script>"""
        val r = RecipeDiscovery.preview(html,"https://www.tavolartegusto.it/ricetta/pasta/","Tavolartegusto","zucchine")!!
        assertEquals(1,r.relevance)
        assertEquals(25,r.minutes)
        assertEquals("Primo",r.category)
        assertEquals(120,r.feedbackCount)
        assertEquals(4.555555,r.rating!!,0.00001)
        assertNull(RecipeDiscovery.preview(html,"https://www.tavolartegusto.it/ricetta/pasta/","Tavolartegusto","cioccolato"))
    }
    @Test fun nextPageSearchTargetsOnlyTheChosenDomain() {
        val url = RecipeSearchQueries.bing("misya.info", "pasta zucchine", 10)
        assertTrue(url.contains("site%3Amisya.info"))
        assertTrue(url.contains("first=11"))
        assertFalse(url.contains("giallozafferano.it"))
    }
    @Test fun rssDiscoveryNoLongerStopsAfterFourLinksPerSite() {
        val links = (1..16).joinToString("") {
            "<item><link>https://www.misya.info/ricetta/prova-" + it + ".htm</link></item>"
        }
        val xml = "<rss><channel>" + links + "</channel></rss>"
        assertEquals(12, RecipeDiscovery.searchLinks(xml, "misya.info").size)
    }

    @Test fun preferenceDeviationsAreDisplayedWithoutExcludingPublishedRecipes() {
        val r = WebRecipe("Lenticchie in umido", "", "https://www.misya.info/ricetta/lenticchie.htm",
            "Misya", category = "Contorno", difficulty = "Media", minutes = 50,
            ingredients = "200 g lenticchie\n150 g pomodoro")
        assertEquals(listOf(r), RecipeRanking.order(listOf(r), "lenticchia, pomodori"))
        val notices = RecipePreferences.notices(r, "Secondo", "Facile", "Veloce")
        assertEquals(3, notices.size)
        assertTrue(notices.any { it.contains("Contorno") && it.contains("Secondo") })
        assertTrue(notices.any { it.contains("Media") && it.contains("Facile") })
        assertTrue(notices.any { it.contains("50") && it.contains("30") })
        assertTrue(RecipePreferences.notices(r, "Contorno", "Media", "Lunga").isEmpty())
    }

    @Test fun articlesAndCommentsCannotBecomeRatedRecipes() {
        assertNull(RecipeDiscovery.preview("<title>Pasta</title>","https://www.agrodolce.it/pasta","Agrodolce","pasta"))
        val html = """<script type="application/ld+json">{"@type":"Recipe","name":"Pasta zucchine","commentCount":500}</script>"""
        assertNull(RecipeDiscovery.preview(html,"https://www.agrodolce.it/pasta","Agrodolce","zucchine"))
    }
    @Test fun publisherOrderDoesNotOverrideRecipeRelevanceAndNewDomainsParticipate() {
        val sites = linkedMapOf("Nuova fonte" to "ricette.example.org", "Misya" to "misya.info")
        RecipeSources.defaults.forEach { (name,domain) -> if(domain !in sites.values) sites[name]=domain }
        RecipeSources.configure(sites)
        val custom=item("Pasta zucchine","https://ricette.example.org/pasta",4.5,100)
        val giallo=item("Pasta zucchine","https://ricette.giallozafferano.it/Pasta.html",5.0,1000)
        val misya=item("Pasta zucchine","https://www.misya.info/ricetta/pasta.htm",4.8,500)
        assertTrue(RecipeSources.trusted(custom.url))
        assertEquals(listOf(giallo,misya,custom),RecipeRanking.order(listOf(custom,misya,giallo),"zucchine"))
        assertEquals("esempio.it",RecipeSources.normalizeDomain("https://www.esempio.it/ricetta/pasta"))
        assertNull(RecipeSources.normalizeDomain("https://127.0.0.1/"))
        assertNull(RecipeSources.normalizeDomain("https://user:pass@esempio.it/"))
    }
}
