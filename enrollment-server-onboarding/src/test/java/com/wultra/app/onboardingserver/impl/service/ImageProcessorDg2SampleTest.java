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
import org.springframework.core.io.ClassPathResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test of {@link ImageProcessor} with a real face image read from the chip data group 2.
 * <p>
 * The sample is a ReadID preproduction specimen document (Utopia), a 299x400 JFIF image, not personal data.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ImageProcessorDg2SampleTest {

    private static final String DG2_FACE_SAMPLE = "readid/dg2-face-sample.jpg";
    private static final int MINIMAL_WIDTH = 400;

    private final ImageProcessor tested = new ImageProcessor();

    @Test
    void upscalesChipFaceImageToMinimalWidth() throws Exception {
        final byte[] sample = new ClassPathResource(DG2_FACE_SAMPLE).getContentAsByteArray();
        assertThat(ImageIO.read(new ByteArrayInputStream(sample)).getWidth()).isLessThan(MINIMAL_WIDTH);
        final Image image = Image.builder()
                .data(sample)
                .filename("FaceImage.jpg")
                .build();

        final Image result = tested.upscaleImage(new OwnerId(), image, MINIMAL_WIDTH);

        final BufferedImage upscaled = ImageIO.read(new ByteArrayInputStream(result.getData()));
        assertThat(upscaled).isNotNull();
        assertThat(upscaled.getWidth()).isGreaterThanOrEqualTo(MINIMAL_WIDTH);
        assertThat(result.getFilename()).isEqualTo("FaceImage.png");
    }
}
