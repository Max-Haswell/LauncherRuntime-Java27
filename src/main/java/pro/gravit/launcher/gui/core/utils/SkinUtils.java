package pro.gravit.launcher.gui.core.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import pro.gravit.launcher.base.Downloader;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.RasterFormatException;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.IntBuffer;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

public class SkinUtils {

    private static final Logger logger =
            LoggerFactory.getLogger(SkinUtils.class);

    private static final int MAX_SKIN_DOWNLOAD_BYTES = 10 * 1024 * 1024;
    private static final long MAX_SKIN_PIXELS = 16_777_216L;
    public static final HttpClient client = Downloader.newHttpClientBuilder().build();

    public static BufferedImage sumBufferedImage(BufferedImage img1, BufferedImage img2) {
        int wid = Math.max(img1.getWidth(), img2.getWidth());
        int height = Math.max(img1.getHeight(), img2.getHeight());
        BufferedImage result = new BufferedImage(wid, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = result.createGraphics();
        Color oldColor = g2.getColor();
        g2.setPaint(Color.WHITE);
        g2.fillRect(0, 0, wid, height);
        g2.setColor(oldColor);
        g2.drawImage(img1, null, 0, 0);
        g2.drawImage(img2, null, 0, 0);
        g2.dispose();
        return result;
    }

    public static BufferedImage scaleImage(BufferedImage origImage, int width, int height) {
        if (origImage == null) return null;
        java.awt.Image resized = origImage.getScaledInstance(width, height, java.awt.Image.SCALE_FAST);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics2D = image.createGraphics();
        graphics2D.drawImage(resized, 0, 0, null);
        graphics2D.dispose();
        return image;
    }

    public static BufferedImage downloadSkin(URI url) {
        if (url == null) {
            return null;
        }
        String scheme = url.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || url.getHost() == null || url.getUserInfo() != null) {
            logger.warn("Skin URL must be an absolute HTTP or HTTPS URL without user info");
            return null;
        }
        try {
            var response = client.send(HttpRequest.newBuilder()
                                                  .uri(url)
                                                  .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/45.0.2454.85 Safari/537.36")
                                                  .timeout(Duration.of(10, ChronoUnit.SECONDS))
                                                  .build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() >= 300 || response.statusCode() < 200) {
                    logger.warn("Skin download failed (HTTP {})", response.statusCode());
                    return null;
                }
                byte[] data = input.readNBytes(MAX_SKIN_DOWNLOAD_BYTES + 1);
                if (data.length > MAX_SKIN_DOWNLOAD_BYTES) {
                    logger.warn("Skin response exceeds the {} byte limit", MAX_SKIN_DOWNLOAD_BYTES);
                    return null;
                }
                try (ImageInputStream imageInput = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
                    if (imageInput == null) return null;
                    var readers = ImageIO.getImageReaders(imageInput);
                    if (!readers.hasNext()) {
                        logger.warn("Skin response was not a supported image");
                        return null;
                    }
                    ImageReader reader = readers.next();
                    try {
                        reader.setInput(imageInput, true, true);
                        int width = reader.getWidth(0);
                        int height = reader.getHeight(0);
                        if (width <= 0 || height <= 0 || (long) width * height > MAX_SKIN_PIXELS) {
                            logger.warn("Skin response has unsafe dimensions {}x{}", width, height);
                            return null;
                        }
                        return reader.read(0);
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException | InterruptedException | IllegalArgumentException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            logger.debug("Could not download skin ({})", e.getClass().getSimpleName());
            return null;
        }
    }

    public static BufferedImage getHeadLayerFromSkinImage(BufferedImage image) {
        int width = image.getWidth();
        int renderScale = width / 64;
        int size = 8 * renderScale;
        int x_offset = 5 * 8 * renderScale;
        int y_offset = 8 * renderScale;
        logger.debug("SkinHead debug: W: {} Scale: {} Offset: {}", width, renderScale, size);
        return image.getSubimage(x_offset, y_offset, size, size);
    }

    public static BufferedImage getHeadFromSkinImage(BufferedImage image) {
        int width = image.getWidth();
        int renderScale = width / 64;
        int offset = 8 * renderScale;
        logger.debug("SkinHead debug: W: {} Scale: {} Offset: {}", width, renderScale, offset);
        return image.getSubimage(offset, offset, offset, offset);
    }

    public static Image convertToFxImage(BufferedImage image) {
        if (image == null) return null;
        return convertToFxImageJava8(image);
    }

    public static Image convertToFxImageJava8(BufferedImage image) {
        int bw = image.getWidth();
        int bh = image.getHeight();
        switch (image.getType()) {
            case BufferedImage.TYPE_INT_ARGB:
            case BufferedImage.TYPE_INT_ARGB_PRE:
                break;
            default:
                BufferedImage converted = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D graphics2D = converted.createGraphics();
                graphics2D.drawImage(image, 0, 0, null);
                graphics2D.dispose();
                image = converted;
                break;
        }
        WritableImage writableImage = new WritableImage(bw, bh);
        DataBufferInt raster = (DataBufferInt) image.getRaster().getDataBuffer();
        int scan = image.getRaster()
                        .getSampleModel() instanceof SinglePixelPackedSampleModel singlePixelPackedSampleModel
                ? singlePixelPackedSampleModel.getScanlineStride()
                : 0;
        PixelFormat<IntBuffer> pf = image.isAlphaPremultiplied()
                ? PixelFormat.getIntArgbPreInstance()
                : PixelFormat.getIntArgbInstance();
        writableImage.getPixelWriter().setPixels(0, 0, bw, bh, pf, raster.getData(), raster.getOffset(), scan);
        return writableImage;
    }

    public static class SkinEntry {
        final URI url;
        final URI avatarUrl;
        SoftReference<Optional<BufferedImage>> imageRef = new SoftReference<>(null);
        SoftReference<Optional<BufferedImage>> avatarRef = new SoftReference<>(null);
        SoftReference<Optional<Image>> fxImageRef = new SoftReference<>(null);
        SoftReference<Optional<Image>> fxAvatarRef = new SoftReference<>(null);

        public URI getUrl() {
            return url;
        }

        public URI getAvatarUrl() {
            return avatarUrl;
        }

        public SkinEntry(URI url) {
            this.url = url;
            this.avatarUrl = null;
        }

        public SkinEntry(URI url, URI avatarUrl) {
            this.url = url;
            this.avatarUrl = avatarUrl;
        }

        public synchronized BufferedImage getFullImage() {
            Optional<BufferedImage> result = imageRef.get();
            if (result == null) { // It is normal
                result = Optional.ofNullable(downloadSkin(url));
                imageRef = new SoftReference<>(result);
            }
            return result.orElse(null);
        }

        public synchronized Image getFullFxImage() {
            Optional<Image> result = fxImageRef.get();
            if (result == null) { // It is normal
                BufferedImage image = getFullImage();
                if (image == null) return null;
                result = Optional.ofNullable(convertToFxImage(image));
                fxImageRef = new SoftReference<>(result);
            }
            return result.orElse(null);
        }

        public synchronized BufferedImage getHeadImage() {
            Optional<BufferedImage> result = avatarRef.get();
            if (result == null) { // It is normal
                if(avatarUrl != null) {
                    result = Optional.ofNullable(downloadSkin(avatarUrl));
                } else {
                    BufferedImage image = getFullImage();
                    if (image == null) return null;
                    if (image.getWidth() < 64 || image.getWidth() % 64 != 0
                            || (image.getHeight() != image.getWidth() && image.getHeight() != image.getWidth() / 2)) {
                        logger.warn("Unsupported skin dimensions {}x{}", image.getWidth(), image.getHeight());
                        result = Optional.empty();
                    } else {
                        try {
                            result = Optional.of(sumBufferedImage(
                                    getHeadFromSkinImage(image), getHeadLayerFromSkinImage(image)));
                        } catch (RasterFormatException error) {
                            logger.warn("Could not extract skin head", error);
                            result = Optional.empty();
                        }
                    }
                }
                avatarRef = new SoftReference<>(result);
            }
            return result.orElse(null);
        }

        public synchronized Image getHeadFxImage() {
            Optional<Image> result = fxAvatarRef.get();
            if (result == null) { // It is normal
                BufferedImage image = getHeadImage();
                if (image == null) return null;
                result = Optional.ofNullable(convertToFxImage(image));
                fxAvatarRef = new SoftReference<>(result);
            }
            return result.orElse(null);
        }
    }
}