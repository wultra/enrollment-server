/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2023 Wultra s.r.o.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.wultra.app.onboardingserver.impl.service;

import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for {@link ImageProcessor}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Slf4j
class ImageProcessorTest {

    private static final String SELFIE_PHOTO_PATH = "/images/specimen_photo.jpg";

    private final ImageProcessor tested = new ImageProcessor();

    @Test
    void testUpscaleImage_bigEnough() throws Exception {
        final byte[] data = readFile();
        final Image image = Image.builder()
                .data(data)
                .filename("specimen_photo.jpg")
                .build();

        final Image result = tested.upscaleImage(new OwnerId(), image, 200);

        assertEquals(data.length, result.getData().length);
        assertEquals("specimen_photo.jpg", result.getFilename());
    }

    @Test
    void testUpscaleImage() throws Exception {
        testUpscaleImageInternal();
    }

    /**
     * Set system property {@code com.wultra.app.onboardingserver.impl.service.ImageProcessorTest} to {@code persist}
     * to save result into the temp directory.
     */
    @Test
    @EnabledIfSystemProperty(named = "com.wultra.app.onboardingserver.impl.service.ImageProcessorTest", matches = "persist")
    void testUpscaleImage_saveTempFile(final @TempDir(cleanup = CleanupMode.NEVER) Path tempDir) throws Exception {
        final Image result = testUpscaleImageInternal();
        final Path path = tempDir.resolve(result.getFilename());
        logger.info("Writing upscale image to {}", path);
        Files.write(path, result.getData());
    }

    private Image testUpscaleImageInternal() throws Exception {
        final byte[] data = readFile();
        final Image image = Image.builder()
                .data(data)
                .filename("specimen_photo.jpg")
                .build();

        final Image result = tested.upscaleImage(new OwnerId(), image, 400);

        assertTrue(result.getData().length > data.length);
        assertEquals("specimen_photo.png", result.getFilename());
        return result;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testUpscaleImage_customType(final boolean alpha) throws Exception {
        final byte[] data = customTypePng(alpha);
        assertEquals(BufferedImage.TYPE_CUSTOM, ImageIO.read(new ByteArrayInputStream(data)).getType());
        final Image image = Image.builder()
                .data(data)
                .filename("photo.png")
                .build();

        final Image result = tested.upscaleImage(new OwnerId(), image, 400);

        final BufferedImage resultImage = ImageIO.read(new ByteArrayInputStream(result.getData()));
        assertEquals(400, resultImage.getWidth());
        assertEquals(600, resultImage.getHeight());
        assertEquals(alpha, resultImage.getColorModel().hasAlpha());
        assertEquals("photo.png", result.getFilename());
    }

    /**
     * Create a 16-bit PNG, which is read as {@link BufferedImage#TYPE_CUSTOM}.
     */
    private static byte[] customTypePng(final boolean alpha) throws Exception {
        final ColorModel colorModel = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB), alpha, false,
                alpha ? Transparency.TRANSLUCENT : Transparency.OPAQUE, DataBuffer.TYPE_USHORT);
        final BufferedImage image = new BufferedImage(colorModel, colorModel.createCompatibleWritableRaster(200, 300), false, null);
        final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", outputStream));
        return outputStream.toByteArray();
    }

    private static byte[] readFile() throws Exception {
        try (final InputStream inputStream = ImageProcessorTest.class.getResourceAsStream(SELFIE_PHOTO_PATH)) {
            assertNotNull(inputStream);
            return inputStream.readAllBytes();
        }
    }
}