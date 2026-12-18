package dk.renner.vault.scans.recognition;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CollectorLineTest {
    @BeforeAll
    static void load() {
        OpenCv.load();
    }

    /** A black card with the art box and a collector line, like a Scryfall image. */
    static Mat card(String number, String set) {
        Mat m = new Mat(SiftVerifier.REF_H, SiftVerifier.REF_W, CvType.CV_8UC3, new Scalar(20, 20, 20));
        Imgproc.rectangle(m, new Point(30, 60), new Point(458, 380), new Scalar(90, 140, 60), -1);
        Imgproc.putText(m, number, new Point(8, 640), Imgproc.FONT_HERSHEY_SIMPLEX, 0.45, new Scalar(230, 230, 230), 1);
        Imgproc.putText(m, set + " - EN", new Point(8, 656), Imgproc.FONT_HERSHEY_SIMPLEX, 0.45, new Scalar(230, 230, 230), 1);
        return m;
    }

    @Test
    void picksThePrintingWhoseNumberAndSetThePhotoShows() {
        Mat mh3 = card("R 0459", "MH3"), plain = card("U 0190", "MH3"), promo = card("U 0190", "PMH3");
        // the photo: the 0459 card a few pixels off, darker, with grain
        Mat photo = new Mat();
        Mat shift = Mat.eye(2, 3, CvType.CV_32F);
        shift.put(0, 2, 3);
        shift.put(1, 2, -2);
        Imgproc.warpAffine(mh3, photo, shift, mh3.size());
        photo.convertTo(photo, -1, 0.6, 0);
        Mat noise = new Mat(photo.size(), photo.type());
        Core.randn(noise, 0, 12);
        Core.add(photo, noise, photo);

        double[] s = CollectorLine.scores(photo, List.of(plain, mh3, promo));
        assertThat(s[1]).isGreaterThan(s[0] + CollectorLine.CLEAR_LEAD).isGreaterThan(s[2] + CollectorLine.CLEAR_LEAD);
    }
}
