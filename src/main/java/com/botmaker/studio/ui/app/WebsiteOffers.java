// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.config.AppVersion;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.pilot.account.BotOffer;
import com.botmaker.core.server.CoreClient;
import com.botmaker.core.server.CoreLauncher;
import com.botmaker.core.server.CoreLink;
import com.botmaker.studio.services.CoreEdits;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The bots sent from the website that this Studio offers to open (plan 2026-12-21-website-account.md phase 4): the core
 * keeps each for a day, one per repository ({@code BotOffers}), and tells every watching client; Studio's home shows
 * each as a bar ({@link BotOfferBars}) until <i>Open</i> or <i>Ignore</i>, both of which let the core's offer go.
 * Nothing opens a bot without the user's click.
 */
public final class WebsiteOffers {

    private final ObservableList<BotOffer> shown = FXCollections.observableArrayList();
    private final Consumer<String> dismiss;
    private final Consumer<String> openLink;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("studio-offers").factory());
    private volatile CoreLink link;

    /**
     * @param dismiss  lets the core's offer of a repository go (off the FX thread)
     * @param openLink opens a {@code botmaker://run/<owner>/<repo>} link, as a clicked one would (FX thread)
     */
    public WebsiteOffers(Consumer<String> dismiss, Consumer<String> openLink) {
        this.dismiss = dismiss;
        this.openLink = openLink;
    }

    /** Offers told by the core of this Studio's version, dismissed there when answered. */
    public static WebsiteOffers fromCore(Consumer<String> openLink) {
        WebsiteOffers[] made = new WebsiteOffers[1];
        made[0] = new WebsiteOffers(repo -> made[0].dismissInCore(repo), openLink);
        return made[0];
    }

    /** The offers shown, newest first, on the FX thread. */
    public ObservableList<BotOffer> shown() {
        return shown;
    }

    /** Shows {@code offer} on top, in place of one of the same repository shown before. */
    public void offered(BotOffer offer) {
        shown.removeIf(old -> old.repo().equalsIgnoreCase(offer.repo()));
        shown.add(0, offer);
    }

    /** <i>Open</i>: the offer goes, and its bot opens as its website link would. */
    public void open(BotOffer offer) {
        answered(offer);
        openLink.accept("botmaker://run/" + offer.repo());
    }

    /** <i>Ignore</i>: the offer goes, here and in the core. */
    public void ignore(BotOffer offer) {
        answered(offer);
    }

    /** The bar's question: "Open <name> by <owner> (<rank>) from the website?". */
    public static String sentence(BotOffer offer) {
        return "Open " + offer.name() + " by " + offer.owner() + " (" + offer.rank().displayName() + ") from the website?";
    }

    /** Starts hearing the core's offers, off the FX thread; a core that restarts is heard again. */
    public void watch() {
        worker.execute(() -> {
            try {
                CoreLink tied = CoreLink.connect(CoreEdits.coreDir(), AppVersion.label(), CoreLauncher.process(),
                        event -> { }, call -> { }, new CoreLink.Listener() {
                            @Override
                            public void stopped() {
                            }

                            @Override
                            public void restarted() {
                            }

                            @Override
                            public void lost(IOException why) {
                                link = null;
                                System.err.println("Bots sent from the website are not heard: " + why.getMessage());
                            }
                        });
                tied.rejoin(this::hear);
                hear(tied.client());
                link = tied;
            } catch (IOException e) {
                System.err.println("Bots sent from the website are not heard: " + e.getMessage());
            }
        });
    }

    private void hear(CoreClient client) throws IOException {
        if (client.watchBotOffers(offer -> Platform.runLater(() -> offered(offer))) instanceof EditResult.Refused refused) {
            throw new IOException(refused.reason());
        }
    }

    private void answered(BotOffer offer) {
        shown.remove(offer);
        dismiss.accept(offer.repo());
    }

    private void dismissInCore(String repo) {
        worker.execute(() -> {
            CoreLink tied = link;
            if (tied == null) return;
            try {
                tied.client().dismissBotOffer(repo);
            } catch (IOException e) {
                System.err.println("The core still offers " + repo + ": " + e.getMessage());
            }
        });
    }
}
