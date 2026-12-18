package dk.renner.vault.web;

import dk.renner.vault.images.ImageCache;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** Serves Scryfall images from the local cache (see ImageCache). The browser may keep them for a year. */
@RestController
@RequestMapping("/api/image")
public class ImageController {
    private final ImageCache cache;

    public ImageController(ImageCache cache) {
        this.cache = cache;
    }

    @GetMapping
    public ResponseEntity<?> image(@RequestParam String url) {
        try {
            var img = cache.get(url);
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                    .contentType(MediaType.parseMediaType(img.contentType()))
                    .body(new FileSystemResource(img.file()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        } catch (Exception e) {
            // Offline or Scryfall down: let the browser try Scryfall directly next time
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }
}
