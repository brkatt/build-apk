package com.mangaplus.app.list.ui.adapter

import com.mangaplus.app.list.domain.ListFilterOption

interface QuickFilterClickListener {

	fun onFilterOptionClick(option: ListFilterOption)
}
