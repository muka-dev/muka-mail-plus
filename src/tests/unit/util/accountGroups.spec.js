/*!
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

import { loadCollapsedGroups, saveCollapsedGroups, sortMenuByGroup } from '../../../util/accountGroups.js'

describe('sortMenuByGroup', () => {
	it('keeps groups contiguous and flags the first entry of each named group', () => {
		const menu = [
			{ id: 1, groupName: 'Privat' },
			{ id: 2, groupName: 'Firma' },
			{ id: 3, groupName: 'Privat' },
			{ id: 4, groupName: '' },
		]

		const sorted = sortMenuByGroup(menu)

		expect(sorted.map((entry) => entry.id)).toEqual([1, 3, 2, 4])
		expect(sorted.map((entry) => entry.isGroupStart)).toEqual([true, false, true, false])
	})

	it('returns an empty list for an empty menu', () => {
		expect(sortMenuByGroup([])).toEqual([])
	})
})

describe('collapsed groups storage', () => {
	beforeEach(() => {
		window.localStorage.clear()
	})

	it('returns an empty list when nothing is stored', () => {
		expect(loadCollapsedGroups()).toEqual([])
	})

	it('round-trips the collapsed group names', () => {
		saveCollapsedGroups(['Firma'])

		expect(loadCollapsedGroups()).toEqual(['Firma'])
	})

	it('ignores corrupt storage', () => {
		window.localStorage.setItem('mail.navigation.collapsedGroups', '{not json')

		expect(loadCollapsedGroups()).toEqual([])
	})
})
