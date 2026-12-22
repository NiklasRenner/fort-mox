package dk.renner.vault.scans;

import dk.renner.vault.scans.recognition.CardRecognizer;
import dk.renner.vault.scans.recognition.CardRecognizer.Guide;
import dk.renner.vault.scans.recognition.ReferenceCards;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * The live scanner: each frame the phone captures is saved like a Scan page photo (so every session is test data),
 * then recognised. A confident answer becomes the photo's label straight away, unconfirmed; the user's finish choice
 * or correction confirms it (PUT /api/scans/{id} with confirmed).
 */
@Service
public class LiveScanService {
    private static final Logger log = LoggerFactory.getLogger(LiveScanService.class);

    private final ScanService scans;
    private final CardRecognizer recognizer;
    private final ScanImport toAdd;
    private final ScanSessions sessions;

    public LiveScanService(ScanService scans, CardRecognizer recognizer, ScanImport toAdd, ScanSessions sessions) {
        this.scans = scans;
        this.recognizer = recognizer;
        this.toAdd = toAdd;
        this.sessions = sessions;
    }

    public record Captured(ScanRepository.Photo photo, CardRecognizer.Result result) {}

    /**
     * Recognises a frame and, unless there's no card in it, saves it with the guess. Frames without a card aren't
     * kept: the phone sends one every time the picture holds still.
     * @param force the user pressed Capture now: recognise and keep it even if no card is seen
     */
    public Captured capture(byte[] image, String contentType, String guide, String sleeve, boolean force)
            throws IOException, InterruptedException {
        var tags = ScanTags.clean(null, null, null, sleeve, null, null);
        Guide g = parseGuide(guide);
        CardRecognizer.Result r;
        try {
            r = recognizer.recognize(image, g, force);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Recognition failed", e);
            throw new IOException("Recognition failed: " + e.getMessage(), e);
        }
        if (r.verdict() == CardRecognizer.Verdict.NO_CARD) return new Captured(null, r);

        var saved = scans.save(new ByteArrayInputStream(image), contentType, "live.jpg", tags);
        var best = r.best();
        long id = saved.photo().id();
        if (!saved.duplicate()) {
            toAdd.enlist(id); // every kept card goes on the add-to-collection list, in the open session
            sessions.join(id, sessions.currentOrStart());
        }
        var photo = scans.recordGuess(id, g == null ? null : guide, best == null ? null : best.card().id(),
                best == null ? null : best.inliers(), (int) r.millis());
        // A label to start from: the winner, normal unless it doesn't come in normal. Unconfirmed until the user acts.
        if (best != null && photo.printingId() == null) {
            String finish = ScanTags.defaultFinish(best.card().finishes());
            photo = scans.update(id, new ScanRepository.Tags(null, best.card().id(), finish, photo.sleeve(),
                    photo.lighting(), photo.notes())).orElseThrow();
            // a version the photo doesn't settle is asked on Add scanned cards
            scans.askVersion(id, r.openVersions().stream().map(ReferenceCards.Card::id).toList());
        }
        return new Captured(scans.find(id).orElse(photo), r);
    }

    /** "x,y,w,h" as fractions of the frame; null when missing or nonsense. */
    static Guide parseGuide(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            double[] v = Arrays.stream(s.split(",")).map(String::strip).mapToDouble(Double::parseDouble).toArray();
            if (v.length != 4 || v[2] <= 0.05 || v[3] <= 0.05 || v[0] < -0.5 || v[1] < -0.5 || v[0] + v[2] > 1.5 || v[1] + v[3] > 1.5)
                return null;
            return new Guide(v[0], v[1], v[2], v[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
