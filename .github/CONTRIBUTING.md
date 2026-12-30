# Working on Doxa

## Contribution terms

We accept new contributions only if you agree to [CC0 1.0 Universal](../docs/licensing/LICENSE-CC0) for your original work. By submitting a pull request or patch for inclusion in Doxa, you confirm that you have the authority to make this dedication and dedicate your original contribution to the public domain under CC0. There’s no separate contributor license agreement (CLA) to sign.

The dedication is permanent. Anyone may reuse your original work for any purpose without asking permission or giving credit. Where the law limits a public domain dedication, CC0 provides a fallback license.

If your submission includes work by others, identify its source and license and keep the required notices. The dedication leaves existing rights in Episteme and other third-party material intact. Doxa as a whole remains under [AGPL-3.0-only](../docs/licensing/LICENSE).

## Development and bug reports

Use the `Doxa` branch for the downstream reader. Include the platform, build version and steps to reproduce when reporting a problem. For a rendering issue, a small document that demonstrates the problem helps distinguish a reader bug from book-specific formatting.

See the [development instructions](../AGENTS.md) for Git, build and validation procedures. The original project's [contribution guide](https://github.com/Aryan-Raj3112/episteme/blob/main/CONTRIBUTING.md) covers submissions to Episteme.

## Localization

Doxa uses AI to translate interface text and check meaning across languages. Keep terminology consistent with the [Cloud Library glossary](../docs/reference/glossary.md) where applicable. Preserve format arguments, filenames and paths exactly. Run the same checks as CI from the repository root.

```sh
python3 tools/scripts/i18n_check.py --self-test
python3 tools/scripts/i18n_check.py --baseline tools/scripts/i18n_ci_baseline.json
```

Report a mistranslation as a bug with the language, screen and affected text.
