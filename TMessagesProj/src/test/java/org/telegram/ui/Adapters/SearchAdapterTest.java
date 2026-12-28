package org.telegram.ui.Adapters;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SearchAdapterTest {
    @Test public void phoneBookMatchesEitherNameOrderAndTransliteratedQuery() {
        assertTrue(SearchAdapter.matchesPhoneBookName("Mia", "Chen", new String[]{"mia chen"}));
        assertTrue(SearchAdapter.matchesPhoneBookName("Mia", "Chen", new String[]{"chen mia"}));
        assertTrue(SearchAdapter.matchesPhoneBookName("Mia", "Chen", new String[]{"чен", "chen"}));
        assertFalse(SearchAdapter.matchesPhoneBookName("Mia", "Chen", new String[]{"mika"}));
    }

    @Test public void incompleteNamesDoNotExposeNullText() {
        assertTrue(SearchAdapter.matchesPhoneBookName(null, "Vega", new String[]{"veg"}));
        assertTrue(SearchAdapter.matchesPhoneBookName("Vega", null, new String[]{"veg"}));
        assertFalse(SearchAdapter.matchesPhoneBookName(null, null, new String[]{"null"}));
    }
}
