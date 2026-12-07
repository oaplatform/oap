/*
 * The MIT License (MIT)
 *
 * Copyright (c) Open Application Platform Authors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package oap.mail;

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.ToString;
import oap.util.Cuid;
import oap.util.Dates;
import org.joda.time.DateTime;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * A mail message. {@link #toString()} carries no recipients and no body.
 */
@ToString( of = { "id", "subject", "created", "attempts" } )
public class Message implements Serializable {
    @Serial
    private static final long serialVersionUID = 207713767383114714L;

    /**
     * Unique message id: the queue key (idempotent add) and the local part of the Message-ID header.
     */
    public String id = Cuid.UNIQUE.next();
    public final ArrayList<MailAddress> to = new ArrayList<>();
    public final ArrayList<MailAddress> cc = new ArrayList<>();
    public final ArrayList<MailAddress> bcc = new ArrayList<>();
    public final ArrayList<MailAddress> replyTo = new ArrayList<>();
    public String subject;
    /**
     * The HTML (or the only) part.
     */
    public String body;
    /**
     * The hand-written plain-text alternative of an HTML body; {@code null} - no alternative.
     */
    public String plainText;
    public final LinkedHashMap<String, String> headers = new LinkedHashMap<>();
    public ArrayList<Attachment> attachments = new ArrayList<>();
    public MailAddress from;
    public String contentType = "text/plain";
    public DateTime created = Dates.nowUtc();
    /**
     * Failed delivery attempts.
     */
    public int attempts;
    /**
     * Do not retry before this time; {@code null} - as soon as possible.
     */
    public DateTime nextAttempt;

    @JsonCreator
    public Message( String subject, String body, List<Attachment> attachments ) {
        this.body = body;
        this.subject = subject;
        if( attachments != null ) {
            this.attachments.addAll( attachments );
        }
    }

    public Message() {
        this( null, null, List.of() );
    }
}
