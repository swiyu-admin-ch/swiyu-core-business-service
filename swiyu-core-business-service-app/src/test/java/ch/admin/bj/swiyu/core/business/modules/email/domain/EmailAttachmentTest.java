package ch.admin.bj.swiyu.core.business.modules.email.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class EmailAttachmentTest {

    private static final String FILE_NAME = "receipt.pdf";
    private static final String CONTENT_TYPE = "application/pdf";

    @Test
    void attachmentsWithTheSameContentAreEqual() {
        // GIVEN two attachments whose content is equal but not the same array
        var attachment = attachment("pdf");
        var sameContent = attachment("pdf");

        // THEN
        assertThat(attachment).isEqualTo(sameContent).hasSameHashCodeAs(sameContent);
    }

    @Test
    void attachmentsDifferInEveryField() {
        // GIVEN
        var attachment = attachment("pdf");

        // THEN
        assertThat(attachment)
            .isNotEqualTo(attachment("other"))
            .isNotEqualTo(new EmailAttachment("other.pdf", CONTENT_TYPE, attachment.content()))
            .isNotEqualTo(new EmailAttachment(FILE_NAME, "text/plain", attachment.content()));
    }

    @Test
    void toStringNamesTheSizeInsteadOfTheContent() {
        assertThat(attachment("pdf")).hasToString(
            "EmailAttachment[fileName=receipt.pdf, contentType=application/pdf, contentLength=3]"
        );
    }

    private static EmailAttachment attachment(String content) {
        return new EmailAttachment(FILE_NAME, CONTENT_TYPE, content.getBytes(StandardCharsets.UTF_8));
    }
}
