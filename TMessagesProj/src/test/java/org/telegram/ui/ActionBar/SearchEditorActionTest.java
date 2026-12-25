package org.telegram.ui.ActionBar;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.telegram.ui.ActionBar.ActionBarMenuItem.ActionBarMenuItemSearchListener.isSearchAction;

import android.view.inputmethod.EditorInfo;

import org.junit.Test;

public class SearchEditorActionTest {
    @Test
    public void keyboardSearchDoesNotRequireHardwareEvent() {
        assertTrue(isSearchAction(EditorInfo.IME_ACTION_SEARCH, null));
    }

    @Test
    public void otherEditorActionsDoNotSubmitSearch() {
        assertFalse(isSearchAction(EditorInfo.IME_ACTION_NEXT, null));
        assertFalse(isSearchAction(EditorInfo.IME_ACTION_DONE, null));
        assertFalse(isSearchAction(EditorInfo.IME_NULL, null));
    }
}
