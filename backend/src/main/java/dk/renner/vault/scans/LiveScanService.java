package dk.renner.vault.scans;

import dk.renner.vault.scans.recognition.CardRecognizer;
import dk.renner.vault.scans.recognition.CardRecognizer.Guide;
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

    public LiveScanService(ScanService scans, CardRecognizer recognizer) {
        this.scans = scans;
        this.recognizer = recognizer;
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
        var photo = scans.recordGuess(id, g == null ? null : guide, best == null ? null : best.card().id(),
                best == null ? null : best.inliers(), (int) r.millis());
        // A label to start from: the winner, with its finish when it only comes in one. Unconfirmed until the user acts.
        if (best != null && photo.printingId() == null) {
            String[] finishes = best.card().finishes() == null ? new String[0] : best.card().finishes().split(",");
            String finish = finishes.length == 1 && ScanTags.FINISHES.contains(finishes[0]) ? finishes[0] : null;
            photo = scans.update(id, new ScanRepository.Tags(null, best.card().id(), finish, photo.sleeve(),
                    photo.lighting(), photo.notes())).orElseThrow();
        }
        return new Captured(photo, r);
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
