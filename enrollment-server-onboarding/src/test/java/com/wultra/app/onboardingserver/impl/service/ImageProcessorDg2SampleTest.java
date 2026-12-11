/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2026 Wultra s.r.o.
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
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test of {@link ImageProcessor} with a face image of the size and format read from the chip data group 2.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ImageProcessorDg2SampleTest {

    private static final int MINIMAL_WIDTH = 400;

    private final ImageProcessor tested = new ImageProcessor();

    @Test
    void upscalesChipFaceImageToMinimalWidth() throws Exception {
        final Image image = Image.builder()
                .data(chipFaceImage())
                .filename("FaceImage.jpg")
                .build();

        final Image result = tested.upscaleImage(new OwnerId(), image, MINIMAL_WIDTH);

        final BufferedImage upscaled = ImageIO.read(new ByteArrayInputStream(result.getData()));
        assertThat(upscaled).isNotNull();
        assertThat(upscaled.getWidth()).isGreaterThanOrEqualTo(MINIMAL_WIDTH);
        assertThat(result.getFilename()).isEqualTo("FaceImage.png");
    }

    private static byte[] chipFaceImage() throws Exception {
        final BufferedImage image = new BufferedImage(299, 400, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.LIGHT_GRAY);
        graphics.fillRect(0, 0, 299, 400);
        graphics.setColor(Color.DARK_GRAY);
        graphics.fillOval(70, 80, 160, 220);
        graphics.dispose();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "jpg", out)).isTrue();
        return out.toByteArray();
    }
}
