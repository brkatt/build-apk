package com.mangaplus.app.reader.ui

import com.mangaplus.app.reader.ui.pager.ReaderPage

data class ReaderContent(
	val pages: List<ReaderPage>,
	val state: ReaderState?
)
