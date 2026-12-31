package com.mangaplus.app.explore.ui.adapter

import android.view.View
import com.mangaplus.app.list.ui.adapter.ListHeaderClickListener
import com.mangaplus.app.list.ui.adapter.ListStateHolderListener

interface ExploreListEventListener : ListStateHolderListener, View.OnClickListener, ListHeaderClickListener
