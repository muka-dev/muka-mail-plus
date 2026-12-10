/**
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

const COLLAPSED_GROUPS_STORAGE_KEY = 'mail.navigation.collapsedGroups'

/**
 * Makes accounts of the same group contiguous while keeping their relative order.
 * The first entry of each named group is flagged with isGroupStart.
 *
 * @param {Array<{groupName: string}>} menu entries with a groupName ('' for ungrouped)
 * @return {Array<object>} sorted copies of the entries
 */
export function sortMenuByGroup(menu) {
	const firstPositions = new Map()
	menu.forEach((entry, position) => {
		if (!firstPositions.has(entry.groupName)) {
			firstPositions.set(entry.groupName, position)
		}
	})

	const sorted = [...menu].sort((a, b) => firstPositions.get(a.groupName) - firstPositions.get(b.groupName))
	return sorted.map((entry, position) => ({
		...entry,
		isGroupStart: entry.groupName !== '' && (position === 0 || sorted[position - 1].groupName !== entry.groupName),
	}))
}

/**
 * @return {string[]} names of the groups collapsed in this browser
 */
export function loadCollapsedGroups() {
	try {
		const names = JSON.parse(window.localStorage.getItem(COLLAPSED_GROUPS_STORAGE_KEY) ?? '[]')
		return Array.isArray(names) ? names : []
	} catch {
		return []
	}
}

/**
 * @param {string[]} names names of the groups collapsed in this browser
 */
export function saveCollapsedGroups(names) {
	window.localStorage.setItem(COLLAPSED_GROUPS_STORAGE_KEY, JSON.stringify(names))
}
