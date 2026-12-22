package com.contriblens.process;

import com.contriblens.process.policy.RuleType;
import com.contriblens.process.policy.RuleTypes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RulesTest {

    @Test
    void everyCatalogTypeHasAnImplementation() {
        List<String> catalog = RuleTypes.all().stream().filter(t -> !t.ai()).map(RuleType::type).sorted().toList();
        assertEquals(catalog, Rules.all().keySet().stream().sorted().toList());
    }
}
