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

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;

/**
 * Errors of language independent codecs are transferred as {@code (type, message)} strings.
 */
public final class RemoteErrors {
    private RemoteErrors() {
    }

    public static String type( Throwable throwable ) {
        return throwable.getClass().getName();
    }

    /**
     * Recreates a {@link RuntimeException} of class {@code type} with a public constructor {@code (String)}.
     * The type comes from the server (possibly not a Java one), so other classes ({@link Error}s, checked exceptions,
     * non-throwables) are never instantiated: a {@link RemoteInvocationException} {@code "type: message"} is returned instead.
     */
    public static Throwable recreate( @Nullable String type, @Nullable String message ) {
        if( type != null && !type.isEmpty() ) {
            try {
                Class<?> clazz = Class.forName( type, false, RemoteErrors.class.getClassLoader() );
                if( RuntimeException.class.isAssignableFrom( clazz ) && !Modifier.isAbstract( clazz.getModifiers() ) ) {
                    Constructor<?> constructor = clazz.getConstructor( String.class );
                    return ( Throwable ) constructor.newInstance( message );
                }
            } catch( ReflectiveOperationException | LinkageError | RuntimeException ignored ) {
                // fallback below
            }
        }

        return new RemoteInvocationException( type + ": " + message );
    }
}
