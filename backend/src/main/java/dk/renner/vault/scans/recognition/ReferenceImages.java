package dk.renner.vault.scans.recognition;

import dk.renner.vault.images.ImageCache;
import org.opencv.core.Mat;
import org.opencv.imgcodecs.Imgcodecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/** The Scryfall pictures frames are checked against, and the keypoints of the ones used lately. */
@Component
public class ReferenceImages {
    private static final Logger log = LoggerFactory.getLogger(ReferenceImages.class);
    private static final int KEPT = 120;

    private final ImageCache images;
    private final Map<String, SiftVerifier.Features> features = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SiftVerifier.Features> e) {
            return size() > KEPT; // native memory is freed when the Mat is collected (another request may still use it)
        }
    };

    public ReferenceImages(ImageCache images) {
        this.images = images;
    }

    /** Downloads the cards' pictures in parallel (once; they're cached in data/images). */
    void prefetch(Collection<ReferenceCards.Card> cards) throws InterruptedException {
        try (var downloads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var card : cards) {
                if (known(card) == null) downloads.submit(() -> images.get(card.imageNormal()));
            }
        }
    }

    /** The card's picture, or null when it can't be had. */
    Mat read(ReferenceCards.Card card) {
        try {
            Mat m = Imgcodecs.imread(images.get(card.imageNormal()).file().toString(), Imgcodecs.IMREAD_COLOR);
            return m.empty() ? null : m;
        } catch (Exception e) {
            log.warn("No reference image for {}: {}", card.id(), e.toString());
            return null;
        }
    }

    /** The keypoints of the card's picture, or null when it can't be had. */
    SiftVerifier.Features features(ReferenceCards.Card card, SiftVerifier sift) {
        var known = known(card);
        if (known != null) return known;
        Mat picture = read(card);
        if (picture == null) return null;
        var found = sift.reference(picture);
        picture.release();
        synchronized (features) {
            features.put(card.key(), found);
        }
        return found;
    }

    private SiftVerifier.Features known(ReferenceCards.Card card) {
        synchronized (features) {
            return features.get(card.key());
        }
    }
}
