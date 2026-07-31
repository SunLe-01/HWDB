package com.huaweidb.sqlpolicy.internal;

import java.util.List;
import java.util.Map;
import java.util.Set;

record SqlAstAnalysis(
        Set<String> tables,
        Set<String> columns,
        Set<String> functions,
        List<Integer> dynamicParameterIndexes,
        Map<String, String> aliases) {}
