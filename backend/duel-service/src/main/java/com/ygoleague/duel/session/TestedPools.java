package com.ygoleague.duel.session;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The duel pools the engine is tested against (YGO-132): the {@code pools/*.tsv} files that the coverage gate checks in
 * CI ({@code checkEngineCoverage}) and the bot's card rules are written for, packed into the jar by the build. Adding
 * a pool file is all it takes for the league's lobby to stop calling its cards "untested".
 */
@Component
public class TestedPools {

    private final List<String> names = new ArrayList<>();
    private final Set<Integer> passcodes = new HashSet<>();

    public TestedPools() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:pools/*.tsv");
        for (Resource f : files) {
            String name = f.getFilename();
            if (name == null) continue;
            names.add(name.substring(0, name.length() - ".tsv".length()));
            try (BufferedReader r = new BufferedReader(new InputStreamReader(f.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    passcodes.add(Integer.parseInt(line.split("\t", 2)[0].strip()));
                }
            }
        }
        names.sort(null);
    }

    /** The pools' names (their file names), e.g. "tcg-2008-03-01". */
    public List<String> names() {
        return List.copyOf(names);
    }

    /** Whether a card (by catalog passcode) is in a tested pool. */
    public boolean tested(int passcode) {
        return passcodes.contains(passcode);
    }
}
