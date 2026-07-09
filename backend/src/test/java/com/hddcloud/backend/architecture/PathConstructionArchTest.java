package com.hddcloud.backend.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.hddcloud.backend.security.SafePathResolver;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * Enforces that {@link SafePathResolver} is the only class allowed to construct a
 * {@link java.nio.file.Path} from a raw string via {@code Paths.get} / {@code Path.of} -
 * every other endpoint must go through the resolver instead of building paths itself.
 */
class PathConstructionArchTest {

    private static final DescribedPredicate<JavaMethodCall> CALLS_PATHS_GET_OR_PATH_OF =
            new DescribedPredicate<>("calls Paths.get(..) or Path.of(..)") {
                @Override
                public boolean test(JavaMethodCall call) {
                    String owner = call.getTargetOwner().getFullName();
                    String name = call.getName();
                    return ("java.nio.file.Paths".equals(owner) && "get".equals(name))
                            || ("java.nio.file.Path".equals(owner) && "of".equals(name));
                }
            };

    @Test
    void onlySafePathResolverConstructsPathsFromRawStrings() {
        JavaClasses classes = new ClassFileImporter().importPackages("com.hddcloud.backend");

        ArchRule rule = noClasses()
                .that().areNotAssignableTo(SafePathResolver.class)
                .should().callMethodWhere(CALLS_PATHS_GET_OR_PATH_OF);

        rule.check(classes);
    }
}
