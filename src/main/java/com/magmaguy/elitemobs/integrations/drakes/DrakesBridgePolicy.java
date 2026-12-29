package com.magmaguy.elitemobs.integrations.drakes;

import java.util.Locale;
import java.util.Set;

/** Applies deny-by-default ownership, world and template restrictions. */
final class DrakesBridgePolicy {

    private final Set<String> trustedOwners;
    private final Set<String> worldPrefixes;
    private final Set<String> allowedTemplates;

    DrakesBridgePolicy(Set<String> trustedOwners, Set<String> worldPrefixes, Set<String> allowedTemplates) {
        this.trustedOwners = normalize(trustedOwners);
        this.worldPrefixes = normalize(worldPrefixes);
        this.allowedTemplates = normalize(allowedTemplates);
    }

    boolean allowsOwner(String owner) {
        return owner != null && trustedOwners.contains(normalize(owner));
    }

    boolean allowsWorld(String world) {
        if (world == null) return false;
        if (!DrakesModalityFilter.isWorldAllowed(world)) return false;
        String normalizedWorld = normalize(world);
        return worldPrefixes.stream().anyMatch(normalizedWorld::startsWith);
    }

    boolean allowsTemplate(String template) {
        if (template == null) return false;
        String normalized = normalize(template);
        for (String rule : allowedTemplates) {
            if (rule.endsWith("*")) {
                String prefix = rule.substring(0, rule.length() - 1);
                if (normalized.startsWith(prefix)) return true;
            } else if (rule.equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    boolean allowsSpawn(String owner, String world, String template) {
        return allowsOwner(owner) && allowsWorld(world) && allowsTemplate(template);
    }

    private static Set<String> normalize(Set<String> values) {
        return values.stream().map(DrakesBridgePolicy::normalize).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
