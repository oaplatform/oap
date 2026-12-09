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

package oap.logstream;

import oap.kubernetes.ReplicaUtils;
import oap.reflect.TypeRef;
import oap.template.TemplateAccumulators;
import oap.template.TemplateEngine;
import org.joda.time.DateTime;

import java.util.LinkedHashMap;
import java.util.Map;

import static dev.khbd.interp4j.core.Interpolations.s;

/**
 * The LogIdTemplate class is used to render templates associated with the LogId object.
 *
 * @see LogId
 * @see oap.logstream.disk.AbstractWriter
 */
public class LogIdTemplate {
    /**
     * UTC epoch seconds when the file was created (opened by the writer)
     */
    public static final String LOG_CREATE_SEC = "LOG_CREATE_SEC";
    /**
     * UTC epoch milliseconds when the file was created (opened by the writer)
     */
    public static final String LOG_CREATE_MS = "LOG_CREATE_MS";
    /**
     * the creation time of a render that does not open a file (the rotation key, the pattern validation):
     * a constant, so the creation time never triggers a rotation
     */
    public static final long NO_CREATE_TIME = 0L;

    private final LogId logId;
    private final LinkedHashMap<String, String> variables = new LinkedHashMap<>();

    public LogIdTemplate( LogId logId ) {
        this.logId = logId;
    }

    public LogIdTemplate addVariable( String name, String value ) {
        variables.put( name, value );

        return this;
    }

    public LogIdTemplate addVariables( Map<String, String> variables ) {
        this.variables.putAll( variables );

        return this;
    }

    /**
     * @return true if the template uses {@link #LOG_CREATE_SEC} or {@link #LOG_CREATE_MS}
     */
    public static boolean usesCreateTime( String template ) {
        return template.contains( "LOG_CREATE_" );
    }

    public String render( TemplateEngine templateEngine, String template, DateTime time, Timestamp timestamp, int version, String hostname ) {
        return render( templateEngine, template, time, timestamp, version, hostname, NO_CREATE_TIME );
    }

    /**
     * @param createTimeMillis UTC epoch milliseconds when the file is created, {@link #NO_CREATE_TIME} - not a file creation
     */
    public String render( TemplateEngine templateEngine, String template, DateTime time, Timestamp timestamp, int version, String hostname, long createTimeMillis ) {
        LinkedHashMap<String, String> context = new LinkedHashMap<>();
        init( context, time, timestamp, version, hostname, createTimeMillis );

        context.putAll( variables );

        return templateEngine.getTemplate( s( "LogIdTemplate_${logId.logType}" ), new TypeRef<Map<String, String>>() {}, template, TemplateAccumulators.STRING, null, null ).render( context ).get();
    }

    public void init( Map<String, String> context, DateTime time, Timestamp timestamp, int version, String hostname ) {
        init( context, time, timestamp, version, hostname, NO_CREATE_TIME );
    }

    /**
     * @param createTimeMillis UTC epoch milliseconds when the file is created, {@link #NO_CREATE_TIME} - not a file creation
     */
    public void init( Map<String, String> context, DateTime time, Timestamp timestamp, int version, String hostname, long createTimeMillis ) {
        context.put( "LOG_TYPE", logId.logType );
        context.put( "LOG_VERSION", getHashWithVersion( version, hostname ) );
        context.put( "YEAR", String.valueOf( time.getYear() ) );
        context.put( "MONTH", print2Chars( time.getMonthOfYear() ) );
        context.put( "DAY", print2Chars( time.getDayOfMonth() ) );
        context.put( "HOUR", print2Chars( time.getHourOfDay() ) );
        context.put( "MINUTE", print2Chars( time.getMinuteOfHour() ) );
        context.put( "INTERVAL", print2Chars( timestamp.currentBucket( time ) ) );
        context.put( "LOG_TIME_INTERVAL", String.valueOf( 60 / timestamp.bucketsPerHour ) );
        context.put( "REGION", System.getenv( "REGION" ) );
        context.put( LOG_CREATE_SEC, String.valueOf( createTimeMillis / 1000 ) );
        context.put( LOG_CREATE_MS, String.valueOf( createTimeMillis ) );

        context.putAll( logId.properties );
    }

    public String getHashWithVersion( int version, String hostname ) {
        return "%x%d-%d".formatted( logId.getHash(), ReplicaUtils.getReplicaId( hostname ), version );
    }

    private String print2Chars( int v ) {
        return v > 9 ? String.valueOf( v ) : s( "0${v}" );
    }
}
