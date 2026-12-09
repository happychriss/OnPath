package com.onpath.app.e2e

/**
 * A test class that runs only in its own job, never in the four-shard full E2E run (tools/ci/e2e_run.sh passes
 * `notAnnotation` with this class): ReleaseRundgang (the release walk) and NewcomerE2ETest (needs the TEST map key; its
 * own run in e2e.yml's first-map job). One annotation instead of a `notClass` list: a comma list there honoured only its
 * first class, so NewcomerE2ETest ran keyless in shard 0 and went red (scheduled runs 2026-12-06 … 12-09).
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
annotation class OwnJob
