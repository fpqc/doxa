# One Libre installation across GitHub and F-Droid

Doxa intends to use [F-Droid’s upstream signature verification](https://f-droid.org/en/docs/Reproducible_Builds/). F-Droid rebuilds the app from source, copies the signature from the published GitHub APK onto its rebuild and verifies the result. Doxa keeps the private key offline. A failed comparison blocks distribution of that version through this route.

## Update contract

- Both sources must offer `io.github.fpqc.doxa.libre` under the [same signing certificate](../BUILDING.md#verify-a-project-download). Keep the existing Doxa release key. A separately signed package would break the update path.
- Give each new release a higher Android `versionCode` than any previous Libre release, including candidates. Readers switch by taking the **next newer release** from the other source. Android may ask for confirmation. A store cannot offer an upgrade while its version is behind.
- Test updates in both directions with consecutive versions on a disposable profile. Verify that books, reading position, notes and app settings survive. Do this before claiming cross-channel updates work on a phone.

## Before publishing

1. Run **Doxa checks** and the [F-Droid build check](../../.github/workflows/android-libre-fdroid-check.yml) on the same branch revision. The latter uses the official buildserver image, current fdroiddata configuration and a generated recipe. It runs `fdroid lint` and `fdroid build --test --stop --scan-binary` as an unprivileged user. The container installs the recipe’s system packages and NDK first because local mode skips the build VM’s provisioning step.
2. Check the run identities, artifact digests, checksums, renderer pin and app revision. Save the fdroiddata commit and image digest with the build evidence. Compare the unsigned optimized APK against the independent F-Droid APK with `cmp`. If different, stop and investigate. An APK with matching file contents can still have different ZIP bytes.
3. On the signing machine, verify the existing alignment. Use the verified unsigned input unchanged. With Android Build Tools 37.0.0, pass `--alignment-preserved true` to `apksigner sign`. Supply the existing signing identity through the local signing process. Keep credentials off CI.

```bash
zipalign -c -P 16 4 "$unsigned"
apksigner sign --alignment-preserved true --v4-signing-enabled false \
  --ks "$keystore" --ks-key-alias "$alias" --out "$signed" "$unsigned"
apksigner verify --print-certs "$signed"
zipalign -c -P 16 4 "$signed"
```

4. In a Python environment with `fdroidserver==2.4.6` and the same Build Tools on `PATH`, check the final APK against the independent build. The [offline check](../../tools/scripts/verify_fdroid_apk.py) requires the pinned certificate and an exact byte match after signature copying. It writes only a temporary reconstruction.

```bash
python3 -B tools/scripts/verify_fdroid_apk.py "$signed" "$fdroid_unsigned"
```

## After publishing to GitHub

Run the manual F-Droid workflow on the **release tag**. Tag mode asks fdroidserver to download the published APK and check the signature and signer. No job submits metadata or publishes a release.

To generate the same metadata locally, fetch the release tag and run the following command at that exact revision.

```bash
python3 -B tools/scripts/fdroid_recipe.py --release
```

Review both files under `build/fdroid-release/<commit>/` for the fdroiddata submission. The build’s [binary](https://f-droid.org/en/docs/Build_Metadata_Reference/#Builds.binary) URL uses the GitHub tag and asset name without the Android version suffix. The Android version name retains `-libre`. [AllowedAPKSigningKeys](https://f-droid.org/en/docs/Build_Metadata_Reference/#AllowedAPKSigningKeys) pins the project certificate. Keep both fields when adding new releases. The separate `build/fdroid-draft/` output is for unsigned experiments only.

F-Droid still has to accept the metadata and verify the release on its own infrastructure.

## Doxa 1.0.0

The [optimized build](https://github.com/fpqc/doxa/actions/runs/52918044269) and [independent rebuild](https://github.com/fpqc/doxa/actions/runs/52918067155) of `438c65e3` produced identical unsigned APKs. Copying the release signature onto the independent build reproduced the [published APK](https://github.com/fpqc/doxa/releases/tag/v1.0.0) byte for byte. The Pixel 8 Pro accepted an in-place update from an earlier project-signed test build. Cross-channel installation still needs testing once F-Droid distributes the app.

| APK | SHA-256 |
| --- | --- |
| Unsigned | `24ec5535292dac3e61bf73b0b4cb4972e30032d3a361a055a40fb9a51bff3ea9` |
| Signed | `d596eb386d7f4b0ba9690934906457fef80435ff09c6d2d160436180e7974771` |

## Rehearsal evidence

At [16df169b](https://github.com/fpqc/doxa/commit/16df169bed969f72b443cb878a0b39dfdad2aa36), the [optimized GitHub build](https://github.com/fpqc/doxa/actions/runs/52665966757) and two clean builds using fdroidserver 2.4.6 ([first](https://github.com/fpqc/doxa/actions/runs/52665977192), [repeat](https://github.com/fpqc/doxa/actions/runs/52666245130)) produced byte-identical unsigned APKs.

| Input or output | Revision or SHA-256 |
| --- | --- |
| fdroiddata | `2c7fcf2129c940508caa25181b33087dc5b8545e` |
| Buildserver trixie image | `dee12d536b891127ee984a699ce6542486f652b740f9f8ed56a9fa5b9c8a2bf2` |
| Unsigned Libre | `c8d2f9d823f9fc8ff3bf321ea0e28170d5bcda1f5362b03608d3e9c558ee0742` |

With a disposable signing identity and preserved alignment, fdroidserver verified the GitHub signature against the independent APK and the reconstructed file matched byte for byte.

The published RC1 at `f061ada7` remains a valid Android release. Its original signing step changed ZIP entry offsets, so signature copying failed even against the original unsigned artifact. Keep RC1 as published. Start F-Droid distribution with a later version code using the same certificate.
