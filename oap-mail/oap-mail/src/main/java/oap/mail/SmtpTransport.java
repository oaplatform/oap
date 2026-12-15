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

import com.sun.mail.smtp.SMTPAddressFailedException;
import com.sun.mail.smtp.SMTPSendFailedException;
import com.sun.mail.smtp.SMTPSenderFailedException;
import com.sun.mail.smtp.SMTPTransport;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import oap.util.Dates;
import oap.util.Strings;

import javax.activation.CommandMap;
import javax.activation.DataHandler;
import javax.activation.MailcapCommandMap;
import javax.mail.Address;
import javax.mail.Authenticator;
import javax.mail.MessagingException;
import javax.mail.Part;
import javax.mail.SendFailedException;
import javax.mail.Session;
import javax.mail.internet.AddressException;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ToString( exclude = "authenticator" )
@Slf4j
public class SmtpTransport implements oap.mail.Transport {
    static {
        MailcapCommandMap mc = ( MailcapCommandMap ) CommandMap.getDefaultCommandMap();
        mc.addMailcap( "text/html;; x-java-content-handler=com.sun.mail.handlers.text_html" );
        mc.addMailcap( "text/xml;; x-java-content-handler=com.sun.mail.handlers.text_xml" );
        mc.addMailcap( "text/plain;; x-java-content-handler=com.sun.mail.handlers.text_plain" );
        mc.addMailcap( "multipart/*;; x-java-content-handler=com.sun.mail.handlers.multipart_mixed" );
        mc.addMailcap( "message/rfc822;; x-java-content-handler=com.sun.mail.handlers.message_rfc822" );
        CommandMap.setDefaultCommandMap( mc );
    }

    public final String host;
    public final int port;
    public final boolean tls;
    public final String tlsVersion;
    public final Authenticator authenticator;
    /**
     * Socket connect timeout, ms ({@code mail.smtp.connectiontimeout}).
     */
    public long connectionTimeout = Dates.s( 10 );
    /**
     * Socket read timeout, ms ({@code mail.smtp.timeout}).
     */
    public long timeout = Dates.s( 30 );
    /**
     * Socket write timeout, ms ({@code mail.smtp.writetimeout}).
     */
    public long writeTimeout = Dates.s( 30 );
    /**
     * Implicit TLS (SMTPS, usually port 465).
     */
    public boolean ssl = false;

    public SmtpTransport( String host, int port, boolean tls, Authenticator authenticator ) {
        this( host, port, tls, authenticator, "TLSv1.2" );
    }

    public SmtpTransport( String host, int port, boolean tls, Authenticator authenticator, String tlsVersion ) {
        this.host = host;
        this.port = port;
        this.tls = tls;
        this.authenticator = authenticator;
        this.tlsVersion = tlsVersion;
    }

    Properties properties() {
        Properties properties = new Properties();
        properties.put( "mail.smtp.host", host );
        properties.put( "mail.smtp.port", String.valueOf( port ) );
        properties.put( "mail.smtp.starttls.enable", String.valueOf( tls ) );
        if( tls ) properties.put( "mail.smtp.starttls.required", "true" );
        properties.put( "mail.smtp.ssl.enable", String.valueOf( ssl ) );
        if( tls || ssl ) properties.put( "mail.smtp.ssl.protocols", tlsVersion );
        properties.put( "mail.smtp.auth", String.valueOf( authenticator != null ) );
        properties.put( "mail.smtp.connectiontimeout", String.valueOf( connectionTimeout ) );
        properties.put( "mail.smtp.timeout", String.valueOf( timeout ) );
        properties.put( "mail.smtp.writetimeout", String.valueOf( writeTimeout ) );
        return properties;
    }

    @Override
    public void send( Message message ) {
        deliver( message );
    }

    /**
     * @return the last SMTP server response (carries the provider queue id)
     * @throws MailException {@link MailException#permanent} for an SMTP reply &gt;= 500, an invalid address or
     *                       a CR/LF in the subject, an address or a header
     */
    @Override
    public String deliver( Message message ) {
        log.debug( "sending {}", message.id );
        validate( message );

        Session session = Session.getInstance( properties(), authenticator );
        try {
            MimeMessage mimeMessage = new IdMimeMessage( session, message );
            mimeMessage.setFrom( message.from.toInternetAddress() );
            for( MailAddress recipient : message.to )
                mimeMessage.addRecipient( javax.mail.Message.RecipientType.TO, recipient.toInternetAddress() );
            for( MailAddress recipient : message.cc )
                mimeMessage.addRecipient( javax.mail.Message.RecipientType.CC, recipient.toInternetAddress() );
            for( MailAddress recipient : message.bcc )
                mimeMessage.addRecipient( javax.mail.Message.RecipientType.BCC, recipient.toInternetAddress() );
            if( !message.replyTo.isEmpty() ) {
                List<Address> replyTo = new ArrayList<>();
                for( MailAddress address : message.replyTo ) replyTo.add( address.toInternetAddress() );
                mimeMessage.setReplyTo( replyTo.toArray( new Address[0] ) );
            }
            if( message.subject != null )
                mimeMessage.setSubject( Strings.toQuotedPrintable( message.subject ) );
            for( Map.Entry<String, String> header : message.headers.entrySet() )
                mimeMessage.setHeader( header.getKey(), header.getValue() );

            setContent( mimeMessage, message );

            mimeMessage.saveChanges();

            SMTPTransport transport = ( SMTPTransport ) session.getTransport( "smtp" );
            try {
                transport.connect();
                transport.sendMessage( mimeMessage, mimeMessage.getAllRecipients() );
                String response = transport.getLastServerResponse();
                log.debug( "message {} is sent: {}", message.id, response );
                return response;
            } finally {
                try {
                    transport.close();
                } catch( MessagingException e ) {
                    log.debug( "message {}: close: {}", message.id, e.getMessage() );
                }
            }
        } catch( MessagingException e ) {
            throw new MailException( "message " + message.id + ": " + e.getMessage(), e, isPermanent( e ) );
        }
    }

    private static void setContent( MimeMessage mimeMessage, Message message ) throws MessagingException {
        boolean html = "text/html".equalsIgnoreCase( message.contentType );
        boolean alternative = html && message.plainText != null;

        if( message.attachments.isEmpty() ) {
            if( alternative ) mimeMessage.setContent( alternative( message ) );
            else {
                mimeMessage.setHeader( "Content-Transfer-Encoding", "quoted-printable" );
                mimeMessage.setContent( message.body, message.contentType + "; charset=UTF-8" );
            }
            return;
        }

        HashSet<String> cidIds = new HashSet<>();
        MimeMultipart multipart;
        if( html ) {
            multipart = new Attachments.HtmlMimeMultipart( alternative ? "multipart/alternative" : "text/html" );
            try {
                Matcher m = Pattern.compile( "[\"']cid:(.+)[\"']" ).matcher( message.body );
                while( m.find() )
                    cidIds.add( m.group( 1 ) );
            } catch( Exception e ) {
                log.warn( "Error scanning text/html body for cid-s", e );
            }
        } else {
            multipart = new MimeMultipart();
        }
        MimeBodyPart part = new MimeBodyPart();
        if( alternative ) part.setContent( alternative( message ) );
        else part.setContent( message.body, message.contentType + "; charset=UTF-8" );
        multipart.addBodyPart( part );
        for( Attachment attachment : message.attachments ) {
            try {
                part = new MimeBodyPart();
                if( attachment.getFile() == null )
                    part.setContent( attachment.getContent(), Attachments.makeMimeType( attachment ) );
                else if( attachment.getFile().startsWith( "classpath" ) )
                    part.setDataHandler( new DataHandler( new Attachments.ClasspathDataSource( attachment ) ) );
                else if( attachment.getFile().startsWith( "http" ) )
                    part.setDataHandler( new DataHandler( new Attachments.MimeURLDataSource( attachment ) ) );
                else part.setDataHandler( new DataHandler( new Attachments.MimeFileDataSource( attachment ) ) );
                String cid = attachment.getContentId();
                if( cid != null ) {
                    if( cidIds.contains( cid ) )
                        cid = "<" + cid + ">";
                    part.setHeader( "Content-ID", cid );
                }
                part.setDisposition( attachment.getContentId() != null ? Part.INLINE : Part.ATTACHMENT );
                if( attachment.getName() != null ) part.setFileName( attachment.getName() );
                multipart.addBodyPart( part );
            } catch( MalformedURLException e ) {
                log.warn( "message {}: unable to attach file to email from URL {}", message.id, attachment.getFile(), e );
            }
        }
        mimeMessage.setContent( multipart );
    }

    private static MimeMultipart alternative( Message message ) throws MessagingException {
        MimeMultipart alternative = new MimeMultipart( "alternative" );
        MimeBodyPart plain = new MimeBodyPart();
        plain.setContent( message.plainText, "text/plain; charset=UTF-8" );
        alternative.addBodyPart( plain );
        MimeBodyPart html = new MimeBodyPart();
        html.setContent( message.body, message.contentType + "; charset=UTF-8" );
        alternative.addBodyPart( html );
        return alternative;
    }

    static void validate( Message message ) {
        if( message.from == null ) throw new MailException( "message " + message.id + ": no from", true );
        if( message.to.isEmpty() && message.cc.isEmpty() && message.bcc.isEmpty() )
            throw new MailException( "message " + message.id + ": no recipients", true );
        checkNoCrLf( message, "subject", message.subject );
        checkNoCrLf( message, "from", message.from );
        for( MailAddress address : message.to ) checkNoCrLf( message, "to", address );
        for( MailAddress address : message.cc ) checkNoCrLf( message, "cc", address );
        for( MailAddress address : message.bcc ) checkNoCrLf( message, "bcc", address );
        for( MailAddress address : message.replyTo ) checkNoCrLf( message, "reply-to", address );
        for( Map.Entry<String, String> header : message.headers.entrySet() ) {
            checkNoCrLf( message, "header name", header.getKey() );
            checkNoCrLf( message, "header " + header.getKey(), header.getValue() );
        }
    }

    private static void checkNoCrLf( Message message, String field, MailAddress address ) {
        checkNoCrLf( message, field, address.mail );
        checkNoCrLf( message, field, address.personal );
    }

    private static void checkNoCrLf( Message message, String field, String value ) {
        if( value != null && ( value.indexOf( '\r' ) >= 0 || value.indexOf( '\n' ) >= 0 ) )
            throw new MailException( "message " + message.id + ": CR/LF in " + field, true );
    }

    /**
     * Permanent: an SMTP reply &gt;= 500, a {@link SendFailedException} with invalid addresses, an {@link AddressException}.
     * Everything else (4xx, I/O, timeout, authentication) is transient.
     */
    static boolean isPermanent( MessagingException e ) {
        Exception current = e;
        for( int depth = 0; current != null && depth < 16; depth++ ) {
            // SMTPAddressFailedException extends AddressException: a 4xx rejected recipient is transient
            if( current instanceof SMTPAddressFailedException f ) {
                if( f.getReturnCode() >= 500 ) return true;
            } else if( current instanceof AddressException ) return true;
            if( current instanceof SMTPSenderFailedException f && f.getReturnCode() >= 500 ) return true;
            if( current instanceof SMTPSendFailedException f && f.getReturnCode() >= 500 ) return true;
            if( current instanceof SendFailedException f
                && f.getInvalidAddresses() != null && f.getInvalidAddresses().length > 0 ) return true;

            current = current instanceof MessagingException me ? me.getNextException() : null;
        }
        return false;
    }

    private static class IdMimeMessage extends MimeMessage {
        private final String messageId;

        IdMimeMessage( Session session, Message message ) {
            super( session );
            String mail = message.from.mail;
            int at = mail == null ? -1 : mail.lastIndexOf( '@' );
            String domain = at >= 0 && at < mail.length() - 1 ? mail.substring( at + 1 ).trim() : "localhost";
            if( domain.endsWith( ">" ) ) domain = domain.substring( 0, domain.length() - 1 );
            this.messageId = "<" + message.id + "@" + domain + ">";
        }

        @Override
        protected void updateMessageID() throws MessagingException {
            setHeader( "Message-ID", messageId );
        }
    }
}
