// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.pilot.account.BotOffer;
import com.botmaker.core.sharing.PublisherRank;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WebsiteOffersTest {

    private static final BotOffer SWORD = new BotOffer("LiQiyeDev/SwordXStaff", "Sword x Staff", "LiQiyeDev",
            PublisherRank.ADMIN);

    private final List<String> dismissed = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private final WebsiteOffers offers = new WebsiteOffers(dismissed::add, opened::add);

    @Test
    void offerShowsNamePublisherAndRank() {
        assertEquals("Open Sword x Staff by LiQiyeDev (Official) from the website?", WebsiteOffers.sentence(SWORD));
    }

    @Test
    void ignoreDismisses() {
        offers.offered(SWORD);
        offers.ignore(SWORD);
        assertEquals(List.of(), offers.shown());
        assertEquals(List.of("LiQiyeDev/SwordXStaff"), dismissed);
        assertEquals(List.of(), opened);
    }

    @Test
    void openRunsTheRunLink() {
        offers.offered(SWORD);
        offers.open(SWORD);
        assertEquals(List.of(), offers.shown());
        assertEquals(List.of("LiQiyeDev/SwordXStaff"), dismissed);
        assertEquals(List.of("botmaker://run/LiQiyeDev/SwordXStaff"), opened);
    }

    @Test
    void aRepoSentAgainReplacesItsBarAndGoesOnTop() {
        BotOffer other = new BotOffer("someone/Farm", "Farm", "someone", PublisherRank.COMMUNITY);
        offers.offered(SWORD);
        offers.offered(other);
        offers.offered(new BotOffer("liqiyedev/swordxstaff", "Sword x Staff", "LiQiyeDev", PublisherRank.ADMIN));
        assertEquals(2, offers.shown().size());
        assertEquals("liqiyedev/swordxstaff", offers.shown().getFirst().repo());
    }
}
