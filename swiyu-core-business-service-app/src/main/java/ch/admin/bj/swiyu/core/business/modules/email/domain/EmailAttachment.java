package ch.admin.bj.swiyu.core.business.modules.email.domain;

import java.util.Arrays;
import java.util.Objects;

/**
 * A file resolved for SMTP delivery, separate from the command and the stored email metadata.
 *
 * <p>A record compares an array by reference, so the content is compared explicitly.
 */
public record EmailAttachment(String fileName, String contentType, byte[] content) {
    @Override
    public boolean equals(Object other) {
        return (
            other instanceof EmailAttachment that &&
            Objects.equals(fileName, that.fileName) &&
            Objects.equals(contentType, that.contentType) &&
            Arrays.equals(content, that.content)
        );
    }

    @Override
    public int hashCode() {
        return Objects.hash(fileName, contentType, Arrays.hashCode(content));
    }

    /** Names the size only: the content of a receipt does not belong in a log. */
    @Override
    public String toString() {
        return "EmailAttachment[fileName=%s, contentType=%s, contentLength=%d]".formatted(
            fileName,
            contentType,
            content == null ? 0 : content.length
        );
    }
}
