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

package oap.logstream.disk;

import oap.logstream.LogId;
import oap.logstream.Timestamp;
import oap.template.TemplateEngineFixture;
import oap.template.Types;
import oap.testng.Fixtures;
import oap.util.Dates;
import org.testng.annotations.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class AbstractWriterTest extends Fixtures {
    private final TemplateEngineFixture templateEngineFixture;

    public AbstractWriterTest() {
        templateEngineFixture = fixture( new TemplateEngineFixture() );
    }

    @Test
    public void testFileName() {
        String[] h1Headers = new String[] { "h1" };
        byte[][] strTypes = new byte[][] { new byte[] { Types.STRING.id } };

        LogId lid1 = new LogId( "lt", Map.of( "PREFIX", "ln" ), h1Headers, strTypes );

        Dates.setTimeFixed( 2023, 1, 23, 21, 6, 0 );

        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, "{{ PREFIX }}/{{ LOG_FORMAT_TSV_GZ }}-{{ INTERVAL }}-{{ LOG_VERSION }}-{{% if ORGANIZATION }}{{ ORGANIZATION }}{{% else }}UNKNOWN{{% end }}.{{ LOG_FORMAT }}", lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/tsv.gz-01-855943970-1-UNKNOWN.tsv.gz.rb.gz" );

        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, "{{ PREFIX }}/{{ INTERVAL }}-{{ LOG_VERSION }}-{{ ORGANIZATION }}.{{ LOG_FORMAT }}", lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/01-855943970-1-.tsv.gz.rb.gz" );
        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, "{{ PREFIX }}/{{ INTERVAL }}-{{ LOG_VERSION}}-{{ ORGANIZATION }}.{{ LOG_FORMAT }}", lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/01-855943970-1-.tsv.gz.rb.gz" );

        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, "{{ PREFIX }}/{{ LOG_TIME_INTERVAL }}.log.gz", lid1, Timestamp.BPH_6, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/10.log.gz.rb.gz" );
    }

    @Test
    public void testFileNameCreateTime() {
        String[] h1Headers = new String[] { "h1" };
        byte[][] strTypes = new byte[][] { new byte[] { Types.STRING.id } };

        LogId lid1 = new LogId( "lt", Map.of( "PREFIX", "ln" ), h1Headers, strTypes );

        Dates.setTimeFixed( 2023, 1, 23, 21, 6, 0 );
        long now = Dates.nowUtc().getMillis();

        String filePattern = "{{ PREFIX }}/{{ INTERVAL }}-{{ LOG_VERSION }}-{{ LOG_CREATE_SEC }}-{{ LOG_CREATE_MS }}";

        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, filePattern, lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost", 0, now + 1234 ) )
            .isEqualTo( "ln/01-855943970-1-" + ( now / 1000 + 1 ) + "-" + ( now + 1234 ) + ".rb.gz" );

        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, filePattern, lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/01-855943970-1-0-0.rb.gz" );
    }

    @Test
    public void testFileNameConditional() {
        String[] h1Headers = new String[] { "h1" };
        byte[][] strTypes = new byte[][] { new byte[] { Types.STRING.id } };

        Dates.setTimeFixed( 2023, 1, 23, 21, 6, 0 );

        LogId lid1 = new LogId( "lt", Map.of( "PREFIX", "ln" ), h1Headers, strTypes );
        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.TSV_GZ, "{{ PREFIX }}/{{% if ORGANIZATION and ACCOUNT }}{{ ORGANIZATION }}/{{ ACCOUNT }}/{{% end }}{{ INTERVAL }}-{{ LOG_VERSION }}.{{ LOG_FORMAT }}", lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/01-855943970-1.tsv.gz.rb.gz" );

        lid1 = new LogId( "lt", Map.of( "PREFIX", "ln", "ORGANIZATION", "org1", "ACCOUNT", "acc1" ), h1Headers, strTypes );
        assertThat( AbstractWriter.currentPattern( templateEngineFixture.templateEngine, LogFormat.PARQUET, "{{ PREFIX }}/{{% if ORGANIZATION and ACCOUNT }}{{ ORGANIZATION }}/{{ ACCOUNT }}/{{% end }}{{ INTERVAL }}-{{ LOG_VERSION }}.{{ LOG_FORMAT }}", lid1, Timestamp.BPH_12, 1, Dates.nowUtc(), "localhost" ) )
            .isEqualTo( "ln/org1/acc1/01-855943970-1.parquet.rb.gz" );
    }
}
