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
package oap.mail.velocity;

import lombok.extern.slf4j.Slf4j;
import oap.mail.MailException;
import oap.mail.Template;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.app.event.EventCartridge;
import org.apache.velocity.app.event.ReferenceInsertionEventHandler;
import org.apache.velocity.context.Context;
import org.apache.velocity.runtime.resource.loader.ClasspathResourceLoader;

import java.io.StringWriter;
import java.util.Map;

import static org.apache.velocity.runtime.RuntimeConstants.RESOURCE_LOADER;
import static org.apache.velocity.runtime.RuntimeConstants.RUNTIME_REFERENCES_STRICT;
import static org.apache.velocity.runtime.RuntimeConstants.UBERSPECT_CLASSNAME;

@Slf4j
public class VelocityTemplateTransformer {
    private final VelocityEngine engine = new VelocityEngine();
    private final VelocityEngine strictEngine = new VelocityEngine();

    public VelocityTemplateTransformer() {
        try {
            configure( engine );
            engine.init();

            configure( strictEngine );
            strictEngine.setProperty( RUNTIME_REFERENCES_STRICT, "true" );
            strictEngine.init();
        } catch( Exception e ) {
            throw new MailException( e );
        }
    }

    private static void configure( VelocityEngine engine ) {
        engine.addProperty( "userdirective", XPathDirective.class.getName() );
        engine.addProperty( "userdirective", FormatDateDirective.class.getName() );
        engine.addProperty( UBERSPECT_CLASSNAME, Uberspector.class.getName() );
        engine.setProperty( RESOURCE_LOADER, "classpath" );
        engine.setProperty( "classpath.resource.loader.class", ClasspathResourceLoader.class.getName() );
    }

    public synchronized String transform( Template template ) {
        try {
            VelocityContext context = new VelocityContext();
            Map<String, Object> parameters = template.getParameters();
            for( String key : parameters.keySet() )
                context.put( key, parameters.get( key ) );
            if( template.escape ) {
                EventCartridge eventCartridge = new EventCartridge();
                eventCartridge.addEventHandler( new EscapeReferenceInsertion() );
                eventCartridge.attachToContext( context );
            }
            StringWriter writer = new StringWriter();
            ( template.strict ? strictEngine : engine ).evaluate( context, writer, "mail", template.getContent() );
            writer.close();
            return writer.toString();
        } catch( Exception e ) {
            throw new MailException( e );
        }
    }

    static String escapeXml( String value ) {
        StringBuilder sb = null;
        for( int i = 0; i < value.length(); i++ ) {
            char c = value.charAt( i );
            String replacement = switch( c ) {
                case '&' -> "&amp;";
                case '<' -> "&lt;";
                case '>' -> "&gt;";
                case '"' -> "&quot;";
                case '\'' -> "&#39;";
                default -> null;
            };
            if( replacement != null ) {
                if( sb == null ) {
                    sb = new StringBuilder( value.length() + 16 );
                    sb.append( value, 0, i );
                }
                sb.append( replacement );
            } else if( sb != null ) sb.append( c );
        }
        return sb == null ? value : sb.toString();
    }

    private static class EscapeReferenceInsertion implements ReferenceInsertionEventHandler {
        @Override
        public Object referenceInsert( Context context, String reference, Object value ) {
            return value == null ? null : escapeXml( String.valueOf( value ) );
        }
    }
}
