package mk.seteczaliha.app;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

/** Regression: on-screen back must restore the category, not reset the scanner. */
public class CategoryDetailBackNavigationTest {
    private static String source(String relative) throws Exception {
        Path inModule = java.nio.file.Paths.get("src/main/" + relative);
        Path fromRoot = java.nio.file.Paths.get("app/src/main/" + relative);
        Path file = Files.exists(inModule) ? inModule : fromRoot;
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    @Test public void detailHeaderUsesCategoryAwareBack() throws Exception {
        String html = source("assets/ui.html");
        assertTrue("Details header must use category-aware navigation",
            html.contains("<section id=\"detail\" class=\"hidden\"><div class=\"rescanActions\"><button type=\"button\" class=\"back\" onclick=\"backToResults()\" aria-label=\"Назад\">‹</button>"));
        assertTrue("Category-origin product must remember its position",
            html.contains("categoryProductReturn={scroll}"));
        assertTrue("Back handler must restore the original category",
            html.contains("window.backToResults=()=>{if(categoryProductReturn"));
        assertTrue("Back handler must re-render cached category results",
            html.contains("renderCategories();requestAnimationFrame(()=>window.scrollTo(0,saved.scroll))"));
    }
}
