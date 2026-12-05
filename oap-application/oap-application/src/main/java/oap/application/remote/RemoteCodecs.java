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

package oap.application.remote;

import lombok.extern.slf4j.Slf4j;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import static oap.http.Http.ContentType.APPLICATION_OCTET_STREAM;

/**
 * Registry of {@link RemoteCodec}s: the built-in {@link #JAVA} codec and the codecs found by {@link ServiceLoader}.
 */
@Slf4j
public final class RemoteCodecs {
    public static final RemoteCodec JAVA = new JavaRemoteCodec();

    private RemoteCodecs() {
    }

    public static Optional<RemoteCodec> find( String name ) {
        return Optional.ofNullable( Holder.BY_NAME.get( name ) );
    }

    /**
     * @param contentType request {@code Content-Type}; {@code null}, empty and {@code application/octet-stream} select {@link #JAVA}
     */
    public static Optional<RemoteCodec> byContentType( @Nullable String contentType ) {
        String mediaType = mediaType( contentType );
        if( mediaType.isEmpty() || APPLICATION_OCTET_STREAM.equals( mediaType ) ) return Optional.of( JAVA );

        return Optional.ofNullable( Holder.BY_CONTENT_TYPE.get( mediaType ) );
    }

    public static Collection<RemoteCodec> all() {
        return Holder.BY_NAME.values();
    }

    public static String notFoundMessage( String name ) {
        return "remote codec '" + name + "' not found, add dependency oap:oap-application-remote-" + name;
    }

    /**
     * @return lower case media type without parameters, empty string for {@code null}
     */
    public static String mediaType( @Nullable String contentType ) {
        if( contentType == null ) return "";
        int idx = contentType.indexOf( ';' );
        return ( idx >= 0 ? contentType.substring( 0, idx ) : contentType ).trim().toLowerCase( Locale.ROOT );
    }

    private static final class Holder {
        private static final int MAX_PROVIDER_ERRORS = 64;
        private static final Map<String, RemoteCodec> BY_NAME = new LinkedHashMap<>();
        private static final Map<String, RemoteCodec> BY_CONTENT_TYPE = new LinkedHashMap<>();

        static {
            register( JAVA );
            loadProviders();
            log.debug( "remote codecs {}", BY_NAME.keySet() );
        }

        /**
         * A broken optional codec (e.g. a missing runtime library) is skipped: it must not disable the other codecs.
         * After an error the {@link ServiceLoader} iterator continues with the next provider.
         */
        private static void loadProviders() {
            Iterator<RemoteCodec> iterator = ServiceLoader.load( RemoteCodec.class, RemoteCodecs.class.getClassLoader() ).iterator();
            int errors = 0;
            while( errors < MAX_PROVIDER_ERRORS ) {
                try {
                    if( !iterator.hasNext() ) return;
                    register( iterator.next() );
                } catch( ServiceConfigurationError | LinkageError | RuntimeException e ) {
                    errors++;
                    log.error( "remote codec skipped: {}", e.toString(), e );
                }
            }
        }

        private static void register( RemoteCodec codec ) {
            String name = codec.name();
            String mediaType = mediaType( codec.contentType() );

            RemoteCodec prev = BY_NAME.putIfAbsent( name, codec );
            if( prev != null ) {
                log.warn( "duplicate remote codec '{}': {} ignored, {} is used", name, codec.getClass(), prev.getClass() );
                return;
            }
            if( codec != JAVA ) BY_CONTENT_TYPE.put( mediaType, codec );
        }
    }
}
