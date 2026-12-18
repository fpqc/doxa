# Heurisplit

The Kotlin library and CC0 dedication come from [fpqc/heurisplit](https://github.com/fpqc/heurisplit). REVISION pins the Git object. The Gradle adapter belongs to Doxa. Offline builds need neither a sibling checkout nor a compiler for native ports.

To update, verify the new commit's GitHub parity run. From Doxa run `python third_party/heurisplit/import_snapshot.py ../heurisplit FULL_COMMIT_ID`. Review the diff, invalidate logical artifacts if boundaries can change, and run partition, cache and Android sentence tests. Make all rules changes upstream.
