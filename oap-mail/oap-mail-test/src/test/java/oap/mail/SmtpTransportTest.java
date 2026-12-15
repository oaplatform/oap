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

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import oap.testng.Ports;
import oap.util.Lists;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import javax.mail.Multipart;
import javax.mail.Part;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SmtpTransportTest {
    private GreenMail greenMail;
    private int port;

    @BeforeMethod
    public void start() {
        port = Ports.getFreePort( getClass() );
        greenMail = new GreenMail( new ServerSetup( port, "127.0.0.1", ServerSetup.PROTOCOL_SMTP ) );
        greenMail.start();
    }

    @AfterMethod
    public void stop() {
        greenMail.stop();
    }

    @Test
    public void plainText() throws Exception {
        Message message = message();

        String response = transport( port ).deliver( message );

        assertThat( response ).startsWith( "250" );
        MimeMessage received = single();
        assertThat( received.getSubject() ).isEqualTo( "subject" );
        assertThat( received.isMimeType( "text/plain" ) ).isTrue();
        assertThat( ( ( String ) received.getContent() ).trim() ).isEqualTo( "plain body" );
    }

    @Test
    public void alternative() throws Exception {
        Message message = message();
        message.contentType = "text/html";
        message.body = "<p>Hello</p>";
        message.plainText = "Hello";

        transport( port ).deliver( message );

        MimeMessage received = single();
        assertThat( received.isMimeType( "multipart/alternative" ) ).isTrue();
        assertAlternative( ( Multipart ) received.getContent() );
    }

    @Test
    public void alternativeWithAttachment() throws Exception {
        Message message = message();
        message.contentType = "text/html";
        message.body = "<p>Hello</p>";
        message.plainText = "Hello";
        message.attachments.add( new Attachment( "text/plain", "attached", null, null, "a.txt" ) );

        transport( port ).deliver( message );

        MimeMessage received = single();
        assertThat( received.isMimeType( "multipart/related" ) ).isTrue();
        assertThat( received.getContentType() ).contains( "multipart/alternative" );
        Multipart outer = ( Multipart ) received.getContent();
        assertThat( outer.getCount() ).isEqualTo( 2 );
        assertThat( outer.getBodyPart( 0 ).isMimeType( "multipart/alternative" ) ).isTrue();
        assertAlternative( ( Multipart ) outer.getBodyPart( 0 ).getContent() );
        assertThat( outer.getBodyPart( 1 ).isMimeType( "text/plain" ) ).isTrue();
        assertThat( ( ( String ) outer.getBodyPart( 1 ).getContent() ).trim() ).isEqualTo( "attached" );
        assertThat( outer.getBodyPart( 1 ).getDisposition() ).isEqualTo( Part.ATTACHMENT );
        assertThat( outer.getBodyPart( 1 ).getFileName() ).isEqualTo( "a.txt" );
        assertThat( outer.getBodyPart( 1 ).getContentType() ).contains( "charset" );
    }

    @Test
    public void inlineCidImage() throws Exception {
        Message message = message();
        message.contentType = "text/html";
        message.body = "<p><img src=\"cid:logo\"/></p>";
        message.attachments.add( new Attachment( "image/jpeg", null, "logo", "classpath:///tux.jpeg", "firebid-logo.png" ) );

        transport( port ).deliver( message );

        MimeMessage received = single();
        assertThat( received.isMimeType( "multipart/related" ) ).isTrue();
        Multipart outer = ( Multipart ) received.getContent();
        assertThat( outer.getCount() ).isEqualTo( 2 );
        Part image = outer.getBodyPart( 1 );
        assertThat( image.isMimeType( "image/jpeg" ) ).isTrue();
        assertThat( image.getHeader( "Content-ID" ) ).containsExactly( "<logo>" );
        assertThat( image.getDisposition() ).isEqualTo( Part.INLINE );
        assertThat( image.getFileName() ).isEqualTo( "firebid-logo.png" );
    }

    @Test
    public void htmlWithoutPlainTextIsSinglePart() throws Exception {
        Message message = message();
        message.contentType = "text/html";
        message.body = "<p>Hello</p>";

        transport( port ).deliver( message );

        assertThat( single().isMimeType( "text/html" ) ).isTrue();
    }

    @Test
    public void headers() throws Exception {
        Message message = message();
        message.replyTo.add( new MailAddress( "Support", "support@example.com" ) );
        message.headers.put( "X-Campaign", "c1" );
        message.headers.put( "List-Unsubscribe", "<mailto:unsubscribe@example.com>" );

        transport( port ).deliver( message );

        MimeMessage received = single();
        assertThat( received.getMessageID() ).isEqualTo( "<" + message.id + "@example.com>" );
        assertThat( received.getReplyTo() ).hasSize( 1 );
        assertThat( ( ( InternetAddress ) received.getReplyTo()[0] ).getAddress() ).isEqualTo( "support@example.com" );
        assertThat( received.getHeader( "X-Campaign" ) ).containsExactly( "c1" );
        assertThat( received.getHeader( "List-Unsubscribe" ) ).containsExactly( "<mailto:unsubscribe@example.com>" );
    }

    @Test
    public void crlfInSubjectIsPermanent() {
        Message message = message();
        message.subject = "subject\r\nBcc: victim@example.com";

        assertThatThrownBy( () -> transport( port ).deliver( message ) )
            .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isTrue() );
        assertThat( greenMail.getReceivedMessages() ).isEmpty();
    }

    @Test
    public void crlfInAddressIsPermanent() {
        Message message = message();
        message.to.add( new MailAddress( "Evil\nBcc: victim@example.com", "evil@example.com" ) );

        assertThatThrownBy( () -> transport( port ).deliver( message ) )
            .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isTrue() );
    }

    @Test
    public void crlfInHeaderIsPermanent() {
        Message message = message();
        message.headers.put( "X-Campaign", "c1\r\nBcc: victim@example.com" );

        assertThatThrownBy( () -> transport( port ).deliver( message ) )
            .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isTrue() );
    }

    @Test
    public void rejectedRecipient5xxIsPermanent() throws Exception {
        try( ScriptedSmtpServer server = new ScriptedSmtpServer( "550 5.1.1 no such user" ) ) {
            assertThatThrownBy( () -> transport( server.port() ).deliver( message() ) )
                .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isTrue() );
        }
    }

    @Test
    public void rejectedRecipient4xxIsTransient() throws Exception {
        try( ScriptedSmtpServer server = new ScriptedSmtpServer( "450 4.2.1 mailbox busy" ) ) {
            assertThatThrownBy( () -> transport( server.port() ).deliver( message() ) )
                .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isFalse() );
        }
    }

    @Test
    public void timeoutIsTransient() throws Exception {
        // the kernel completes the TCP handshake from the backlog, the server never greets
        try( ServerSocket silent = new ServerSocket( 0, 50, InetAddress.getLoopbackAddress() ) ) {
            SmtpTransport transport = transport( silent.getLocalPort() );
            transport.timeout = 500;

            long start = System.currentTimeMillis();
            assertThatThrownBy( () -> transport.deliver( message() ) )
                .isInstanceOfSatisfying( MailException.class, e -> assertThat( e.permanent ).isFalse() );
            assertThat( System.currentTimeMillis() - start ).isLessThan( 10_000 );
        }
    }

    private static void assertAlternative( Multipart alternative ) throws Exception {
        assertThat( alternative.getCount() ).isEqualTo( 2 );
        Part plain = alternative.getBodyPart( 0 );
        Part html = alternative.getBodyPart( 1 );
        assertThat( plain.isMimeType( "text/plain" ) ).isTrue();
        assertThat( ( ( String ) plain.getContent() ).trim() ).isEqualTo( "Hello" );
        assertThat( html.isMimeType( "text/html" ) ).isTrue();
        assertThat( ( ( String ) html.getContent() ).trim() ).isEqualTo( "<p>Hello</p>" );
    }

    private MimeMessage single() {
        assertThat( greenMail.waitForIncomingEmail( 5_000, 1 ) ).isTrue();
        MimeMessage[] received = greenMail.getReceivedMessages();
        assertThat( received ).hasSize( 1 );
        return received[0];
    }

    private static SmtpTransport transport( int port ) {
        SmtpTransport transport = new SmtpTransport( "127.0.0.1", port, false, null );
        transport.connectionTimeout = 2_000;
        transport.timeout = 5_000;
        transport.writeTimeout = 5_000;
        return transport;
    }

    private static Message message() {
        Message message = new Message( "subject", "plain body", Lists.empty() );
        message.from = new MailAddress( "sender@example.com" );
        message.to.add( new MailAddress( "recipient@example.com" ) );
        return message;
    }

    /**
     * A minimal SMTP server that answers {@code RCPT TO} with a fixed reply.
     */
    private static class ScriptedSmtpServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Thread thread;

        ScriptedSmtpServer( String rcptReply ) throws Exception {
            serverSocket = new ServerSocket( 0, 50, InetAddress.getLoopbackAddress() );
            thread = Thread.ofVirtual().start( () -> {
                try( Socket socket = serverSocket.accept();
                     BufferedReader in = new BufferedReader( new InputStreamReader( socket.getInputStream(), US_ASCII ) );
                     Writer out = new OutputStreamWriter( socket.getOutputStream(), US_ASCII ) ) {
                    reply( out, "220 scripted ESMTP" );
                    String line;
                    while( ( line = in.readLine() ) != null ) {
                        String command = line.length() >= 4 ? line.substring( 0, 4 ).toUpperCase() : line.toUpperCase();
                        switch( command ) {
                            case "EHLO", "HELO" -> reply( out, "250 scripted" );
                            case "MAIL", "RSET", "NOOP" -> reply( out, "250 OK" );
                            case "RCPT" -> reply( out, rcptReply );
                            case "QUIT" -> {
                                reply( out, "221 bye" );
                                return;
                            }
                            default -> reply( out, "502 not implemented" );
                        }
                    }
                } catch( Exception ignored ) {
                    // the server socket is closed
                }
            } );
        }

        private static void reply( Writer out, String line ) throws Exception {
            out.write( line + "\r\n" );
            out.flush();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            serverSocket.close();
            thread.join( 5_000 );
        }
    }
}
