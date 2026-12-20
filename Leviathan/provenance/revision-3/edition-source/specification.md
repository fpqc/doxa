# Leviathan R3 — Editorial Modernization Specification

## 1. Purpose and editorial philosophy

R3 shall be a conservatively modernized reading edition of Thomas Hobbes's *Leviathan*, independently derived from the Project Gutenberg source text.

Its objective is to present Hobbes's original language in a form that resembles a professionally copyedited modern publication, rather than a lightly normalized transcription of an early modern printed book.

The modernization shall principally operate on the **orthographic, typographical, and syntactic presentation of the text, rather than its linguistic or philosophical substance**.

The reader should encounter Hobbes's vocabulary, grammar, arguments, distinctions, and characteristic prose style without encountering unnecessary difficulties arising from obsolete printing and writing conventions.

The governing editorial principle shall be:

> Modernize the conventions through which the author communicates, but not what the author communicates or the language in which his thought is formulated.

R3 should remain recognizably a seventeenth-century work. It should not read like a contemporary paraphrase, translation, abridgment, or adaptation.

## 2. Principal qualitative objectives

Relative to R2, R3 should pursue the following improvements.

| Dimension | R3 objective |
|---|---|
| Spelling | Comprehensive and context-sensitive normalization |
| Capitalization | Modern semantic and grammatical conventions |
| Punctuation | Modern syntactic punctuation |
| Parentheses | Judicious integration of incidental material |
| Typography | Restrained, consistent, and professionally edited |
| Grammar | Preservation of historical constructions |
| Vocabulary | Preservation of historical and philosophical terminology |
| Sentence structure | Greater clarity without substantive restructuring |
| Paragraphs | Preservation of argumentative organization |
| Headings | Preservation of navigational value without excessive visual interruption |
| Textual accuracy | Independently justified corrections |
| Editorial consistency | Uniform application of documented principles |

The desired improvement is not simply a greater quantity of modernization. It is a more coherent editorial treatment in which capitalization, spelling, punctuation, emphasis, and typography work together.

R3 should consequently prioritize grammatical intelligibility, reading fluency, and textual fidelity over mechanical preservation of historical surface conventions.

## 3. Source authority and editorial independence

### 3.1 Authoritative working source

The Project Gutenberg text shall be the authoritative working source for R3.

R2 may serve as an intermediate working text, provided that its existing alterations can be checked against the Gutenberg source.

Where R2 and Gutenberg differ, R2's reading shall not automatically be presumed correct.

### 3.2 Permitted editorial authorities

Editorial decisions may draw upon:

- General knowledge of Early Modern English.
- Historical and contemporary English dictionaries.
- Established principles of English grammar.
- Standard editorial and typographical conventions.
- Historical knowledge of English orthography.
- Internal textual evidence from the Gutenberg source.
- Independently constructed linguistic examples.

### 3.3 Prohibited dependencies

The production process shall not:

- Consult another modernized edition to resolve individual readings.
- Construct replacement dictionaries from differences between editions.
- Extract punctuation or capitalization decisions from another edition.
- Use another edition as a sentence-level modernization target.
- Measure success by textual similarity to another modernized edition.
- Import another edition's corrections, annotations, or editorial apparatus.
- Provide another modernized edition to the implementing editor or language model as a reference text.

Similarity to another edition may arise naturally from the independent application of generally accepted editorial conventions. Such similarity shall not itself constitute an editorial objective or acceptance criterion.

## 4. Levels of editorial intervention

Every alteration shall belong to one of the following intervention classes.

| Class | Description | Authorization |
|---|---|---|
| A | Mechanical typographical normalization | Generally automatic |
| B | Unambiguous orthographic modernization | Automatic where validated |
| C | Context-sensitive orthographic or grammatical disambiguation | Contextual review |
| D | Punctuation and capitalization requiring syntactic interpretation | Contextual review |
| E | Correction of probable textual corruption | Explicit individual justification |
| F | Substantive rewriting or modernization of expression | Prohibited |

Where an alteration could reasonably belong to more than one class, it shall be treated according to the more restrictive class.

Automation shall not convert a context-sensitive editorial decision into an unconditional replacement merely because the relevant construction occurs frequently.

## 5. Spelling and orthography

### 5.1 Comprehensive spelling normalization

Modernize obsolete, nonstandard, or historically variable spellings wherever the underlying lexical identity is clear.

Modernization shall apply to the spelling of the word, not to its historical meaning.

Independently constructed examples:

| Historical form | Modernized form |
|---|---|
| publick | public |
| musick | music |
| vertue | virtue |
| shew | show |
| compleat | complete |
| joynt | joint |
| antient | ancient |
| perswade | persuade |
| severall | several |
| naturall | natural |
| kingdome | kingdom |
| majestie | majesty |
| philosophie | philosophy |
| warre | war |
| yeare | year |
| happinesse | happiness |

These examples illustrate general orthographic principles and are not an exhaustive replacement dictionary.

### 5.2 Orthographic consistency

Where multiple historical spellings of the same word occur, normalize them to a single accepted modern spelling, unless the difference conveys a meaningful distinction.

Adopt one coherent contemporary spelling standard throughout the edition.

British English is recommended as the default house style because of the work's linguistic and historical setting, although this choice is editorial rather than philologically necessary.

The spelling standard shall govern ordinary variants such as:

| British house style | Alternative American form |
|---|---|
| honour | honor |
| labour | labor |
| favour | favor |
| defence | defense |
| centre | center |
| neighbour | neighbor |

Do not apply dialect normalization to protected proper names, foreign-language passages, or passages whose particular spelling is itself under discussion.

### 5.3 Preserve lexical identity

Do not substitute a modern synonym merely because a historical word is unfamiliar, uncommon, or semantically altered in contemporary English.

For example:

| Historical vocabulary | Treatment |
|---|---|
| wherefore | Retain |
| whereby | Retain |
| therein | Retain |
| notwithstanding | Retain |
| whatsoever | Retain |
| puissance | Retain |
| felicity | Retain |
| similitude | Retain |
| supposition | Retain |

A spelling modernization is permissible when it changes the written form of a word without replacing that word.

A lexical modernization is prohibited when it substitutes a different expression.

### 5.4 Context-sensitive spelling

Resolve historically overlapping spellings according to their grammatical function and intended meaning.

Particular attention shall be given to:

- Temporal versus comparative conjunctions.
- Possessive versus plural forms.
- Historically overlapping adjective spellings.
- Homophones with distinct modern spellings.
- Contractions versus possessives.
- Historically variable compound forms.
- Words whose formerly interchangeable spellings now indicate different lexical meanings.

A historically ambiguous form shall not receive a universal replacement.

Independently constructed examples:

| Historical construction | Modernized construction |
|---|---|
| greater then the former | greater than the former |
| then he departed | then he departed |
| the kings authority | the king's authority |
| the kings assembled | the kings assembled |
| its evident that he erred | it's evident that he erred |
| the creature and its faculties | the creature and its faculties |

Where more than one interpretation remains plausible, retain the source reading or flag the passage for individual review.

### 5.5 Word division and compounding

Normalize obsolete word division and compounding according to contemporary usage, provided that the modernization does not obscure a meaningful grammatical distinction.

Independently constructed examples:

| Historical form | Modernized form |
|---|---|
| him self | himself |
| our selves | ourselves |
| here after | hereafter |
| what so ever | whatsoever |
| never the less | nevertheless |
| any thing | anything, where functioning as an indefinite pronoun |
| every day | every day, where functioning adverbially |

Distinguish lexicalized compounds from genuine combinations of independent words.

Do not apply automatic joining or splitting without regard to grammatical function.

### 5.6 Hyphenation

Apply modern hyphenation conventions.

Remove obsolete hyphens from established closed compounds. Introduce hyphens where necessary to clarify compound modifiers or prevent ambiguity.

Preserve unusual hyphenation when the author is deliberately analyzing a word's constituent parts.

### 5.7 Abbreviations

Normalize ordinary historical abbreviations where the corresponding modern form is established.

| Historical form | Modern form |
|---|---|
| &c. | etc. |
| viz. | viz. |
| i. e. | i.e. |
| e. g. | e.g. |

Do not expand abbreviations into different lexical expressions merely for stylistic convenience.

The punctuation accompanying abbreviations shall follow their grammatical function in the sentence.

### 5.8 Historical inflections

Preserve historical inflectional forms rather than treating them as obsolete spellings.

Retain forms such as:

- hath
- doth
- saith
- maketh
- seemeth
- goeth
- art
- wast
- shalt
- wilt
- hast
- dost

These forms belong to the historical grammar of the work.

Their modernization would constitute grammatical rewriting rather than orthographic normalization.

## 6. Capitalization

### 6.1 General principle

Replace historical common-noun capitalization with capitalization governed by modern grammatical and semantic conventions.

Capitalization shall no longer function as a general means of emphasizing important words, abstract concepts, occupations, institutions, or categories.

Independently constructed example:

**Input:**

> The Knowledge of Causes is necessary to the Understanding of Natural Effects.

**Output:**

> The knowledge of causes is necessary to the understanding of natural effects.

### 6.2 Ordinary common nouns

Lowercase ordinary common nouns unless another capitalization rule applies.

This includes abstract nouns, philosophical categories, human faculties, emotions, political concepts, professions, institutional categories, and generic offices.

The importance of a concept to the author's philosophical system is not sufficient grounds for capitalization.

### 6.3 Philosophical terminology

Do not automatically capitalize technical terms merely because the author defines or repeatedly employs them.

The terminology itself shall be preserved, but its capitalization shall ordinarily follow modern conventions.

A technical distinction shall be conveyed through the author's wording and argument rather than through editorially manufactured capitalization.

### 6.4 Proper nouns and proper adjectives

Retain or restore capitalization for personal names, geographical names, nationalities, named historical events, languages, named religious traditions, and other genuine proper nouns and adjectives.

Historical capitalization shall not determine whether a word is a proper noun.

The determination shall instead be based on its meaning and grammatical function in context.

### 6.5 Titles, offices, and institutions

Capitalize titles when they form part of a proper name or unambiguously function as a proper designation.

Lowercase titles when referring generically to an office, occupation, or category of person.

Independently constructed examples:

| Construction | Treatment |
|---|---|
| King Charles | Capitalize title |
| the kings of Europe | Lowercase generic office |
| the king issued a command | Lowercase ordinary reference |
| the Parliament of a named historical jurisdiction | Capitalize where functioning as a proper name |
| a parliament assembled for deliberation | Lowercase generic institution |

### 6.6 Religious capitalization

Apply a consistent, context-sensitive religious capitalization policy.

Distinguish proper divine designations from generic references to divine beings, and named religious institutions from religious institutions considered generally.

Do not introduce additional reverential capitalization merely because the passage concerns theology.

In particular, pronoun capitalization shall not be used to introduce a theological attitude or emphasis absent from the working source.

### 6.7 Personification and allegorical usage

Retain capitalization where an abstract concept is explicitly personified or functions as a proper allegorical designation.

Do not infer personification solely from historical capitalization.

### 6.8 Capitalization following punctuation

Normalize capitalization after commas, colons, semicolons, parentheses, and quotation marks according to the grammatical status of the following material.

An independent quoted sentence may begin with a capital letter. A continuation of the existing sentence ordinarily shall not.

### 6.9 All-capital expressions

Distinguish typographical display from semantic emphasis.

All-capital words shall not automatically remain uppercase in running prose.

Where capitalization merely reflects historical printing conventions, normalize it. Where it conveys demonstrable emphasis, consider whether that emphasis can be represented through appropriate semantic markup.

Do not automatically convert every capitalized term into italics.

## 7. Punctuation

### 7.1 General principle

Punctuation modernization shall be one of the principal improvements of R3.

Historical punctuation frequently performs rhetorical, prosodic, or typographical functions that differ from contemporary grammatical punctuation.

R3 shall therefore punctuate primarily according to syntactic structure, while preserving rhetorical effects that are meaningful to the argument or prose style.

The objective is not to minimize punctuation indiscriminately. It is to make punctuation accurately represent the relationships between words, phrases, clauses, and sentences.

### 7.2 Unnecessary internal commas

Remove commas that unnecessarily divide closely connected grammatical constituents.

These include commas separating:

- A subject from its verb.
- A verb from its object.
- A preposition from its complement.
- An adjective from the noun it modifies.
- A determiner from its noun.
- An auxiliary verb from its principal verb.
- An infinitive marker from its verb.
- A conjunction from a directly coordinated constituent.

Independently constructed examples:

| Input | Output |
|---|---|
| The cause of this motion, is unknown. | The cause of this motion is unknown. |
| Men desire, the continuance of their lives. | Men desire the continuance of their lives. |
| It proceeds from, the nature of the thing. | It proceeds from the nature of the thing. |
| The motion of bodies, and spirits. | The motion of bodies and spirits. |
| He endeavours to, comprehend the matter. | He endeavours to comprehend the matter. |

Exceptions shall be made where intervening material genuinely requires punctuation.

### 7.3 Coordination

Punctuate coordinated words, phrases, and clauses according to their syntactic complexity.

Ordinary pairs of coordinated words or phrases shall not receive a comma solely because they are joined by a conjunction.

A comma may remain appropriate when:

- The coordinated clauses are independent.
- The coordination is unusually complex.
- The absence of a comma would introduce ambiguity.
- A parenthetical element intervenes.
- The punctuation conveys a demonstrably important rhetorical distinction.

Do not remove commas before conjunctions through a universal search-and-replace operation.

### 7.4 Enumerations and lists

Use modern punctuation for enumerations.

Adopt a consistent policy for serial commas. A serial comma is recommended where it prevents ambiguity and may be adopted as the general house style.

Use semicolons to separate complex list items containing internal commas where appropriate.

Do not change the number, order, or membership of items in an enumeration.

### 7.5 Restrictive and nonrestrictive clauses

Punctuate relative clauses according to their grammatical and semantic function.

A restrictive clause ordinarily shall not be separated from its antecedent by commas.

A nonrestrictive clause ordinarily shall receive paired commas or another appropriate parenthetical treatment.

Independently constructed examples:

**Restrictive:**

> Those persons who consent are obliged by their consent.

**Nonrestrictive:**

> The magistrate, who had already consented, proceeded with the business.

This distinction is potentially substantive. Incorrect punctuation may change the scope of a proposition.

Where the intended scope is uncertain, the passage shall receive individual review.

Do not substitute *that* for *which*, or *which* for *that*, merely to conform to contemporary stylistic preferences.

### 7.6 Introductory and subordinate clauses

Use commas where they clarify the boundary between an introductory or subordinate clause and the principal clause.

Independently constructed example:

**Input:**

> When the understanding is occupied with many things at once it may mistake one for another.

**Output:**

> When the understanding is occupied with many things at once, it may mistake one for another.

Short introductory elements need not invariably receive commas.

Punctuation shall reflect complexity and intelligibility rather than a mechanical rule based on clause position.

### 7.7 Correlative constructions

Preserve the grammatical unity of correlative constructions.

Particular attention shall be given to:

- either ... or
- neither ... nor
- both ... and
- not only ... but also
- such ... as
- so ... that
- as ... as
- whether ... or
- the one ... the other

Historical punctuation separating the constituent parts of these constructions may be removed where unnecessary.

Do not alter the conjunctions themselves.

### 7.8 Semicolons

Reevaluate historical semicolons according to modern usage.

A semicolon may appropriately separate:

- Closely related independent clauses.
- Complex members of an enumeration.
- Parallel propositions.
- Substantial rhetorical divisions within a long sentence.

Replace a semicolon with a comma where it unnecessarily interrupts a subordinate construction.

Replace it with a colon where the subsequent material clearly explains, specifies, or enumerates the preceding proposition.

Replace it with a full stop only where sentence division is independently justified.

Independently constructed example:

**Input:**

> He affirmed this; because he had formerly observed the like.

**Output:**

> He affirmed this because he had formerly observed the like.

The retention or replacement of a semicolon shall depend on grammatical function rather than its frequency or appearance.

### 7.9 Colons

Use colons principally to introduce:

- Explanations.
- Enumerations.
- Definitions.
- Specifications.
- Formal quotations.
- Amplifications of preceding propositions.

Historical colons may be replaced where they function as obsolete equivalents of commas, semicolons, or full stops.

Do not introduce a colon where it would incorrectly divide a verb or preposition from its necessary complement.

### 7.10 Sentence-ending punctuation

Correct sentence-ending punctuation where the grammatical function of the sentence is clear.

Distinguish direct questions from indirect questions, interrogative constructions from declarative ones, and genuine exclamations from emphatic assertions.

Do not modernize rhetorical questions into declarative statements.

### 7.11 Paired punctuation

Ensure that parenthetical expressions, quotations, and nonrestrictive clauses have complete and logically consistent punctuation.

A modernization that removes one member of a punctuation pair shall reconsider the other member.

Particular attention shall be given to overlapping commas, parentheses, and quotation boundaries.

### 7.12 Rhetorical punctuation

Retain punctuation where it materially contributes to:

- Deliberate parallelism.
- Rhetorical accumulation.
- Contrast.
- Antithesis.
- Argumentative progression.
- Irony.
- Deliberate interruption.
- The measured presentation of a complex argument.

R3 shall not flatten all rhetorical punctuation into undifferentiated grammatical prose.

Nevertheless, the mere presence of historical punctuation does not establish that it carries a distinctive rhetorical function.

### 7.13 Punctuation density

Review passages containing unusually dense punctuation for unnecessary syntactic interruptions.

The desired result is a smoother reading experience in which punctuation directs attention toward genuine grammatical and argumentative boundaries.

Punctuation density may be used as a diagnostic measure, but not as a target to be optimized.

No fixed percentage of commas, semicolons, or parentheses shall be removed.

## 8. Parenthetical material

### 8.1 General principle

Historical parentheses shall be evaluated according to their function rather than retained or removed indiscriminately.

Parentheses may indicate:

- Incidental observations.
- Qualifications.
- Definitions.
- Examples.
- Cross-references.
- Authorial commentary.
- Necessary subordinate information.
- Explanatory digressions.
- Interruptions of the main syntactic structure.

Different functions may warrant different modern treatments.

### 8.2 Integration into running prose

Replace parentheses with commas where the enclosed material is a short, grammatically integrated parenthetical expression.

Independently constructed example:

**Input:**

> This opinion (as I have formerly declared) is grounded upon experience.

**Output:**

> This opinion, as I have formerly declared, is grounded upon experience.

Remove the enclosing punctuation entirely where the material is essential to the grammatical construction and does not function parenthetically.

### 8.3 Retention of substantive parentheses

Retain parentheses where they clarify the separation between the principal proposition and a substantial qualification or digression.

Independently constructed example:

> The agreement remains valid (unless some condition of its validity was expressly excluded by the parties) during the period appointed.

The parentheses may assist the reader in recognizing the structure of a complex proposition.

Their removal is not inherently an improvement.

### 8.4 Nested parentheses

Reduce unnecessary nesting where this can be accomplished through ordinary punctuation without changing the relationship between the enclosed propositions.

Where several parenthetical levels convey distinct logical relationships, preserve those relationships.

Do not simplify nested parentheses at the cost of obscuring the scope of a qualification.

### 8.5 Dashes as alternatives

An em dash may replace parentheses or paired commas where the enclosed material functions as a marked interruption or substantial rhetorical aside.

Dashes shall be introduced sparingly.

They shall not become a general substitute for every historical parenthetical construction.

### 8.6 Logical scope

The editor shall verify that parenthetical modernization does not alter:

- The proposition being qualified.
- The antecedent of a reference.
- The scope of an exception.
- The conditions of a definition.
- The membership of an enumeration.
- The distinction between an assertion and an illustration.

Where a change would require selecting between plausible philosophical interpretations, preserve the source punctuation or flag the passage.

## 9. Sentence structure and historical syntax

### 9.1 Preservation of word order

Preserve the author's word order except where correcting independently established textual corruption.

Do not rearrange clauses to create a more contemporary sentence structure.

### 9.2 Preservation of historical syntax

Retain characteristic historical constructions, including:

- Subjunctive constructions.
- Archaic relative constructions.
- Inverted word order.
- Historical auxiliary usage.
- Historical pronominal forms.
- Historical comparative constructions.
- Elliptical expressions.
- Historically permissible agreement patterns.
- Historical placement of adverbs.
- Repeated conjunctions and prepositions.

A construction shall not be treated as defective merely because it would be unusual in contemporary prose.

### 9.3 Long sentences

Do not impose a maximum sentence length.

Long periodic sentences are characteristic of early modern philosophical argument and may express relationships that would be weakened by arbitrary division.

Sentence-level modernization should first attempt to improve intelligibility through internal punctuation.

A long sentence may be divided only where:

1. The division occurs at a clear grammatical boundary.
2. Both resulting sentences remain grammatically complete.
3. The relationship between propositions remains apparent.
4. No words need to be added, deleted, or reordered.
5. The rhetorical progression is substantially preserved.

Sentence division shall remain an exceptional intervention rather than a routine readability technique.

### 9.4 Fragments and ellipsis

Preserve deliberate fragments and elliptical constructions.

Do not supply missing verbs, subjects, conjunctions, or complements merely to satisfy contemporary grammatical expectations.

Distinguish an elliptical expression from an independently demonstrable transcription error.

### 9.5 Repetition

Preserve repetitions of words, phrases, conjunctions, and constructions.

Do not eliminate repetition as redundant or stylistically undesirable.

In philosophical prose, repetition may perform definitional, logical, rhetorical, or argumentative functions.

### 9.6 Discourse markers

Preserve expressions such as *therefore*, *wherefore*, *for*, *but*, *nevertheless*, *consequently*, and comparable historical connective forms.

Their punctuation may be modernized, but the expressions themselves shall not be replaced by contemporary alternatives.

## 10. Grammatical and textual corrections

### 10.1 Distinguish modernization from correction

R3 shall distinguish between changing a historical convention and correcting a probable error in the working source.

A spelling modernization does not require the presumption that the historical spelling was erroneous.

A textual correction, by contrast, changes the reading supplied by the working source and therefore requires stronger justification.

### 10.2 Permissible corrections

A correction may be considered where the source contains:

- An obvious typographical duplication.
- A malformed word with a uniquely recoverable form.
- An unmistakable transcription artifact.
- A broken quotation or punctuation boundary.
- A demonstrably incorrect character.
- A grammatical construction that cannot reasonably be explained by historical English and for which the intended reading is strongly established by internal evidence.

### 10.3 Impermissible corrections

Do not correct:

- Unusual historical grammar.
- Philosophically surprising assertions.
- Apparent contradictions in the author's reasoning.
- Historically inaccurate factual claims.
- Unfamiliar terminology.
- Deliberate irregularity.
- Apparent stylistic awkwardness.
- Unusual but possible collocations.
- Theological or political positions.

### 10.4 Standards of evidence

A substantive correction shall require more than the fact that an alternative reading sounds more natural.

The editor shall consider:

- Historical grammatical possibilities.
- The surrounding sentence.
- The surrounding argument.
- Parallel constructions elsewhere in the working source.
- The likelihood of a transcription or printing error.
- Whether the intended reading is uniquely recoverable.

Where uncertainty persists, retain the source reading.

### 10.5 Documentation

Every substantive correction shall be recorded in an editorial change register containing:

| Field | Required content |
|---|---|
| Location | Chapter and paragraph identifier |
| Source reading | Exact working-source text |
| Revised reading | Proposed correction |
| Classification | Nature of the suspected error |
| Justification | Independently derived evidence |
| Confidence | High, moderate, or unresolved |
| Review status | Accepted, rejected, or deferred |

Unresolved substantive corrections shall not be silently incorporated into the published text.

## 11. Typography and semantic emphasis

### 11.1 Typographical restraint

Use typography to express textual structure and meaningful distinctions, rather than to reproduce every historical printing convention.

The principal running text should have a calm and visually consistent appearance.

### 11.2 Italics

Preserve explicit emphasis where its presence and function are established by the working source.

Italics may also be used for established modern typographical purposes, including:

- Titles of works.
- Unassimilated foreign expressions.
- Words discussed as words.
- Certain formal examples.
- Demonstrable contrastive emphasis.

Do not italicize every philosophical term upon its first occurrence.

Do not infer authorial italics solely from historical capitalization or from capitalization introduced by a transcriber.

Where the working source does not distinguish original capitalization from converted typographical emphasis, the editor shall acknowledge that limitation and avoid speculative reconstruction.

### 11.3 Boldface

Do not introduce boldface into the author's running prose for pedagogical emphasis.

Boldface may be used in headings, navigational elements, and other editorially distinct apparatus.

### 11.4 Small capitals

Small capitals may be used as a restrained display convention in headings or chapter-opening typography.

They shall not be employed as a replacement for ordinary common-noun capitalization.

Where small capitals are purely decorative, implement them through styling rather than by changing the underlying textual capitalization.

### 11.5 Quotation marks

Normalize quotation marks to a consistent typographical convention.

Distinguish:

- Direct quotations.
- Words mentioned as linguistic expressions.
- Formal definitions where explicitly marked as such.
- Nested quotations.
- Apostrophes and quotation marks.

Do not introduce quotation marks around every definition or technical term.

Quotation boundaries shall be based on the working source and the grammatical structure of the passage.

### 11.6 Apostrophes

Use typographically correct apostrophes and normalize their grammatical application.

Distinguish singular possessives, plural possessives, contractions, historical elisions, and ordinary plurals.

Do not introduce an apostrophe solely because a noun ends in *s*.

### 11.7 Dashes and ellipses

Normalize dash lengths and ellipsis typography where their textual functions are clear.

Distinguish hyphens, en dashes, and em dashes.

Do not introduce ellipses to indicate editorial omission, since omission of the author's substantive text is outside the modernization mandate.

### 11.8 Whitespace

Normalize:

- Multiple spaces between words.
- Spaces before punctuation.
- Inconsistent spacing around quotation marks.
- Accidental line-break artifacts.
- Unnecessary blank paragraphs.
- Nonsemantic indentation.
- Inconsistent spacing within abbreviations.

Preserve whitespace and lineation where they carry structural significance, including verse, tables, and specialized arrangements of text.

## 12. Marginal summaries and structural headings

### 12.1 Distinguish textual preservation from visual presentation

Historical marginal summaries and other argumentative labels are part of the source's textual apparatus.

Their preservation does not require their presentation as prominent subsection headings within the running prose.

R3 should distinguish the logical organization of the work from the visual interruption created by its display.

### 12.2 Preserve source-derived summaries

Retain marginal summaries supplied by the working source.

Modernize their spelling, capitalization, and punctuation under the same general principles governing the main text.

Do not rewrite them as contemporary summaries.

Do not generate replacement headings through paraphrase.

### 12.3 Reduce visual prominence

Where marginal summaries have been converted into headings in R2, reconsider their visual hierarchy.

A recommended approach is to present them as subordinate structural labels with restrained typography, modest spacing, and less prominence than chapter headings.

They should assist navigation without making the work resemble a modern textbook divided into numerous short sections.

### 12.4 Optional reading modes

Where the publication format permits, maintain a single underlying textual representation with alternative presentation modes:

| Mode | Presentation |
|---|---|
| Continuous reading | Minimal visual interruption from marginal summaries |
| Study reading | Marginal summaries visibly associated with relevant passages |
| Navigation | Marginal summaries available as internal anchors or subordinate navigation entries |

A marginal summary suppressed in a particular visual presentation shall remain preserved in the underlying edition.

Reading modes shall not create different substantive versions of the author's text.

### 12.5 Semantic markup

Mark marginal summaries according to their textual function rather than treating them exclusively as typographical headings.

Where practical, preserve:

- Their original wording, subject to permitted modernization.
- Their relationship to the relevant passage.
- Their position in the source sequence.
- Stable identifiers.
- Their distinction from editorially generated content.

### 12.6 Chapter headings

Preserve the substance and order of chapter headings.

Apply modern title or sentence capitalization consistently.

Normalize punctuation within headings according to modern grammatical conventions.

Do not replace historical chapter titles with shorter or more contemporary formulations.

## 13. Paragraphs and document structure

### 13.1 Paragraph preservation

Preserve paragraph boundaries by default.

Paragraph structure frequently reflects argumentative organization and should not be treated merely as a visual convention.

### 13.2 Paragraph division

A paragraph may be divided only where there is a clear reason grounded in the structure of the text.

Permissible reasons may include:

- A demonstrable formatting artifact.
- An embedded list requiring semantic representation.
- A formal quotation requiring distinct presentation.
- A clearly marked transition obscured by transcription formatting.

Paragraphs shall not be divided simply because they exceed a preferred length.

### 13.3 Paragraph combination

Do not combine separate paragraphs merely to produce a smoother visual appearance.

Where a paragraph boundary is demonstrably a transcription artifact, combination may be permitted and documented.

### 13.4 Lists and enumerated propositions

Preserve the author's enumeration of propositions, causes, consequences, distinctions, and other ordered material.

Use semantic list markup where appropriate without introducing additional numbering or altering the order of items.

Do not transform ordinary argumentative prose into lists solely to make it more accessible.

### 13.5 Specialized textual structures

Preserve the meaningful organization of:

- Tables.
- Classification schemes.
- Diagrams.
- Verse.
- Formal definitions.
- Enumerated arguments.
- Embedded documents.
- Extended quotations.
- Cross-references.

Such material may require separate editorial processing rather than the rules used for ordinary running prose.

### 13.6 Overall completeness

Preserve all substantive components supplied by the working source, including introductory material, dedications, parts, chapters, conclusions, and authorial apparatus.

Distinguish the author's text from transcription notes, publication metadata, licensing material, and modern editorial notices.

## 14. Foreign languages, quotations, and references

### 14.1 Foreign-language material

Do not apply English spelling modernization rules to Latin, Greek, or other foreign-language passages.

Foreign expressions shall receive appropriate typographical treatment without being translated or lexically substituted.

Normalize foreign-language characters only where their correct identity is unambiguous.

### 14.2 Etymological discussions

Protect passages in which the author discusses spelling, word formation, linguistic derivation, or relationships between words.

Ordinary spelling modernization may be inappropriate where the historical written form is itself the object of discussion.

### 14.3 Scriptural quotations

Preserve the historical wording of scriptural quotations.

Do not substitute quotations from modern Bible translations.

Orthographic and typographical modernization may be applied where it does not alter wording, meaning, or an argument concerning the quoted language.

### 14.4 Other quotations

Preserve the wording of quotations from historical authorities.

Do not replace them with quotations obtained from modern editions or translations.

Do not silently correct the author's quotation against a different textual tradition.

### 14.5 References and citations

Normalize the typographical presentation of references where their identity is clear.

Preserve the cited work, chapter, verse, section, page, or other referent.

Do not introduce new citations, cross-references, or explanatory notes into the author's text without explicitly distinguishing them as editorial apparatus.

## 15. Readability and stylistic quality

### 15.1 Target reading experience

R3 should resemble an edition prepared by a competent contemporary copy editor who has been instructed to preserve historical language.

A reader should rarely be distracted by punctuation or capitalization that serves no recognizable modern function.

The prose should appear internally coherent even when its vocabulary and grammar remain historical.

### 15.2 Readability without simplification

Readability shall be improved through:

- Familiar spelling.
- Consistent capitalization.
- Grammatically intelligible punctuation.
- Clear presentation of subordinate material.
- Restrained typography.
- Appropriate spacing.
- Coherent structural hierarchy.

Readability shall not be improved through lexical simplification, paraphrase, abridgment, or explanatory interpolation.

### 15.3 Preservation of authorial voice

Retain the author's characteristic:

- Formality.
- Periodic sentence construction.
- Logical progression.
- Repetition.
- Rhetorical questions.
- Analogies.
- Irony.
- Contrasts.
- Qualifications.
- Definitional precision.
- Historical idiom.

R3 should reduce the reader's encounter with obsolete editorial conventions, not the reader's encounter with Hobbes.

### 15.4 Avoidance of mechanical conservatism

Do not retain a historical convention solely because it appears in the working source.

Where a convention can be modernized confidently without substantive consequences, modernization is preferable.

This principle is particularly applicable to ordinary capitalization, obsolete spelling, redundant commas, inappropriate semicolons, and nonsemantic typographical irregularities.

### 15.5 Avoidance of excessive intervention

Do not alter a passage solely because an alternative formulation would be more elegant.

A modernization is not an opportunity to improve the author's composition.

When the choice is between stylistic improvement and preservation of historical expression, preservation shall prevail.

## 16. Processing methodology

### 16.1 Separate editorial passes

R3 should be produced through distinct editorial passes rather than a single unrestricted modernization operation.

| Pass | Function |
|---|---|
| 1 | Source preparation and structural identification |
| 2 | Protection of specialized textual material |
| 3 | Mechanical typographical normalization |
| 4 | Unambiguous spelling modernization |
| 5 | Context-sensitive orthographic modernization |
| 6 | Semantic capitalization |
| 7 | Syntactic punctuation modernization |
| 8 | Parenthetical treatment |
| 9 | Typographical and structural presentation |
| 10 | Independently justified textual corrections |
| 11 | Fidelity and consistency auditing |
| 12 | Publication validation |

Each pass shall have a defined scope.

A pass authorized to modify punctuation shall not independently rewrite vocabulary or syntax.

### 16.2 Source preparation

Establish stable identifiers for the working text's parts, chapters, paragraphs, headings, and specialized textual components.

Maintain an unmodified reference copy of the Gutenberg source.

Record the source version and transformation history.

### 16.3 Protected textual regions

Identify passages requiring restricted modernization before applying general rules.

Protected regions may include foreign-language passages, etymological discussions, quotations, tables, verse, proper names, and specialized notation.

Protection may be operation-specific. A passage protected against spelling modernization may remain eligible for whitespace normalization.

### 16.4 Contextual processing

Context-sensitive operations shall receive sufficient surrounding text to determine grammatical function and semantic relationships.

A complete paragraph should ordinarily be available when modernizing its punctuation.

Additional surrounding paragraphs or chapter context shall be consulted where necessary.

Isolated sentence processing is insufficient for decisions involving antecedents, argumentative scope, historical terminology, or the structure of extended reasoning.

### 16.5 Conservative uncertainty handling

When the editor cannot confidently determine the appropriate modernization, the source reading shall be retained and optionally flagged.

Uncertainty shall not be resolved by inventing a plausible replacement.

### 16.6 Avoidance of cumulative drift

Each stage shall remain traceable to the original working source.

Successive modernization passes shall not gradually transform an initially conservative change into substantive rewriting.

Repeated processing should converge toward a stable editorial result rather than continually discovering new stylistic improvements.

### 16.7 Separation of content and presentation

Maintain a distinction between textual modernization and publication styling.

For example, heading display, margins, spacing, and decorative small capitals should ordinarily be controlled through semantic markup and stylesheets rather than modifications to the underlying text.

## 17. Automation policy

### 17.1 Suitable deterministic operations

Deterministic processing is appropriate for:

- Whitespace normalization.
- Character normalization.
- Established one-to-one spelling substitutions.
- Unambiguous abbreviation normalization.
- Typographical punctuation normalization.
- Structural identifier generation.
- Consistency checking.
- Markup validation.
- Detection of suspicious patterns.

### 17.2 Operations requiring contextual judgment

Context-sensitive processing is required for:

- Comparative and temporal conjunctions.
- Possessive disambiguation.
- Proper-noun capitalization.
- Religious capitalization.
- Restrictive and nonrestrictive clauses.
- Complex coordination.
- Semicolon replacement.
- Parenthetical integration.
- Sentence division.
- Ambiguous compound forms.
- Suspected textual errors.

These operations shall not rely exclusively on regular expressions or unconditional replacement tables.

### 17.3 Language-model processing

If a language model is employed, it shall receive a narrowly defined editorial mandate.

The following instruction may serve as its governing constraint:

> Act as a conservative copy editor of Early Modern English. Modernize spelling, capitalization, punctuation, and typography according to contemporary editorial conventions. Preserve the author's vocabulary, historical grammar, word order, propositions, rhetorical character, and argumentative structure. Do not paraphrase, summarize, explain, expand, abridge, or stylistically rewrite the passage. Apply context-sensitive changes only when independently justified. When uncertain, preserve the source reading.

The model shall not be instructed to imitate another editor, reproduce another edition, or predict how a particular modernizer would treat a passage.

### 17.4 Model-output verification

Language-model output shall not be accepted solely because it appears fluent.

Every alteration shall be classifiable under an authorized intervention category.

Unexpected changes to lexical content, word order, paragraph organization, or textual completeness shall trigger review.

## 18. Editorial change tracking

### 18.1 Change classification

Maintain a machine-readable or otherwise systematically reviewable record of changes.

Recommended categories include:

| Code | Intervention |
|---|---|
| ORTH | Unambiguous spelling modernization |
| ORTH-C | Context-sensitive spelling modernization |
| COMP | Compound and word-division normalization |
| CAPS | Capitalization |
| PUNC | Punctuation |
| PAREN | Parenthetical treatment |
| TYPO | Typographical normalization |
| ABBR | Abbreviation normalization |
| STRUCT | Structural presentation |
| CORR | Independently justified textual correction |
| FLAG | Unresolved editorial uncertainty |

### 18.2 Traceability

Each revised passage shall be traceable to its corresponding source passage.

Where a change cannot be confidently classified, it shall be treated as potentially unauthorized.

### 18.3 Documentation granularity

Routine mechanical changes may be documented through transformation rules and aggregate records.

Context-sensitive or substantive changes should be individually recoverable.

Corrections affecting lexical content shall always receive individual documentation.

## 19. Quality assurance

### 19.1 Textual completeness audit

Verify that every substantive source component appears in R3.

The audit shall detect:

- Missing chapters.
- Missing paragraphs.
- Truncated passages.
- Duplicated passages.
- Lost marginal summaries.
- Missing quotations.
- Missing foreign-language material.
- Omitted enumerations.
- Broken cross-references.
- Accidental deletion of words.

### 19.2 Lexical fidelity audit

Compare the lexical sequence of R3 with that of the working source after accounting for authorized orthographic, typographical, and word-division changes.

Unexpected lexical substitutions, additions, deletions, or reorderings shall be flagged.

Particular attention shall be given to changes involving:

- Negation.
- Modality.
- Quantification.
- Conjunctions.
- Pronouns.
- Prepositions.
- Conditional expressions.
- Comparative expressions.
- Numbers.
- Named entities.

Even a minor alteration involving these elements may materially change a philosophical proposition.

### 19.3 Historical grammar audit

Verify that historical grammatical forms have not been unintentionally modernized.

The audit shall detect changes such as:

| Protected source form | Unauthorized replacement |
|---|---|
| hath | has |
| doth | does |
| thou | you |
| maketh | makes |
| shall | will |
| unto | to |
| whence | from where |
| whereof | of which |

Such alterations shall ordinarily be rejected.

### 19.4 Capitalization audit

Review residual capitalization of common nouns and abstract concepts.

Review inconsistent treatment of:

- Proper names.
- Titles.
- Offices.
- Named institutions.
- Religious designations.
- Philosophical terminology.
- Sentence openings.
- Quotations.
- Headings.

Residual historical capitalization shall be retained only where it has an independently identifiable function.

### 19.5 Spelling consistency audit

Detect inconsistent modernization of equivalent historical forms.

Check that the selected spelling standard is applied consistently.

Exclude protected lexical and textual distinctions from mechanical normalization.

### 19.6 Punctuation audit

Review passages containing:

- Unnecessary subject–verb commas.
- Unnecessary verb–object commas.
- Semicolons interrupting dependent constructions.
- Unbalanced parentheses.
- Unbalanced quotation marks.
- Inconsistent list punctuation.
- Ambiguous relative-clause punctuation.
- Unnecessary punctuation between coordinated words.
- Excessive clusters of punctuation.
- Ambiguous sentence boundaries.

Automated detection shall identify candidates for review, not establish that a change is necessarily required.

### 19.7 Parenthetical audit

Verify that parenthetical modernization has preserved the logical relationships between principal propositions and qualifications.

Check that removed parentheses have not introduced ambiguity or changed the apparent scope of an exception, definition, or assertion.

### 19.8 Argumentative fidelity audit

Review passages where punctuation or structural changes could affect philosophical meaning.

Especially scrutinize definitions, conditional propositions, classifications, exceptions, deductions, and conclusions.

The revised punctuation shall not imply a logical relationship that is unsupported by the working source.

### 19.9 Independent reading audit

Review representative passages without simultaneously displaying the working source.

Assess whether the revised text:

- Appears professionally copyedited.
- Uses familiar orthography.
- Exhibits coherent punctuation.
- Maintains consistent capitalization.
- Reads naturally despite its historical grammar.
- Avoids distracting typographical irregularities.
- Preserves the recognizable character of early modern prose.

Then review the same passages against the working source to verify fidelity.

The independent reading audit shall not use another modernized edition as a benchmark.

### 19.10 EPUB validation

Verify the publication's:

- Markup validity.
- Chapter order.
- Table of contents.
- Internal links.
- Structural identifiers.
- Character encoding.
- Stylesheet consistency.
- Heading hierarchy.
- Reflowable presentation.
- Accessibility of structural elements.
- Preservation of specialized textual structures.

The modernization shall be usable as an electronic reading edition, not merely correct as extracted plain text.

## 20. Independent test suite

### 20.1 Purpose

Establish an editorial test suite using independently constructed examples of historical English.

Tests shall demonstrate both appropriate modernization and appropriate nonintervention.

The suite shall not contain paired examples extracted from another modernized edition.

### 20.2 Positive tests

| Input | Expected output |
|---|---|
| The Knowledge of Naturall Causes, is desirable. | The knowledge of natural causes is desirable. |
| The Prince hath Power, and Authority. | The prince hath power and authority. |
| He is greater then his Brother. | He is greater than his brother. |
| The Reason of this; is not apparent. | The reason of this is not apparent. |
| This opinion (as was formerly said) is uncertain. | This opinion, as was formerly said, is uncertain. |
| He considered the Matter by him self. | He considered the matter by himself. |
| When the Cause is removed the Effect ceaseth. | When the cause is removed, the effect ceaseth. |
| The Arts, which men exercise for their maintenance, are many. | The arts which men exercise for their maintenance are many. |

The final example assumes a restrictive reading. A corresponding nonrestrictive test shall establish that comma removal depends on context.

### 20.3 Negative tests

The following constructions illustrate forms that must not be modernized through grammatical rewriting.

| Input | Unauthorized output |
|---|---|
| He hath sufficient knowledge. | He has sufficient knowledge. |
| Whence this consequence followeth. | From this, the consequence follows. |
| Whatsoever he requireth. | Whatever he requires. |
| The thing whereof we speak. | The thing of which we speak. |
| There be divers opinions. | There are various opinions. |
| He endeavoureth to attain felicity. | He attempts to achieve happiness. |

### 20.4 Ambiguity tests

Construct paired tests demonstrating that superficially similar forms can require different treatment.

For example:

| Input | Required treatment |
|---|---|
| The kings departed. | Retain plural noun |
| The kings command was obeyed. | Introduce singular possessive if one king is established |
| He was wiser then. | Retain temporal conjunction |
| He was wiser then his companion. | Normalize comparative conjunction |
| The men who consented departed. | Retain restrictive clause |
| The men, who had all consented, departed. | Retain nonrestrictive clause |

The test suite shall reward correct contextual discrimination rather than the maximum number of alterations.

### 20.5 Regression testing

Reapply the test suite whenever modernization rules are modified.

A new rule shall not be accepted if it introduces unauthorized changes into previously valid examples.

Where two rules conflict, textual fidelity and semantic preservation shall take precedence.

## 21. Recommended changes in editorial emphasis from R2 to R3

The highest-priority qualitative change should be the transition from isolated orthographic normalization to coordinated editorial modernization.

| Priority | Area | Recommended development |
|---|---|---|
| Critical | Capitalization | Systematically replace historical capitalization with modern semantic capitalization |
| Critical | Punctuation | Reassess punctuation according to complete grammatical constructions |
| Critical | Spelling | Resolve residual historical and ambiguous spellings contextually |
| Critical | Fidelity | Establish comprehensive detection of unauthorized lexical changes |
| High | Parentheses | Integrate incidental expressions where logical scope remains clear |
| High | Consistency | Establish a documented and uniform house style |
| High | Structural presentation | Make subordinate textual apparatus less visually intrusive |
| High | Typography | Distinguish meaningful emphasis from historical display conventions |
| Moderate | Sentence boundaries | Permit exceptional, independently justified adjustments |
| Moderate | Textual corrections | Resolve only strongly established source defects |
| Prohibited | Vocabulary | Do not substitute contemporary synonyms |
| Prohibited | Grammar | Do not replace historical grammatical constructions |
| Prohibited | Argument | Do not clarify by rewriting philosophical propositions |

Capitalization and punctuation deserve particular attention because they affect nearly every page of an early modern work.

Their systematic modernization can substantially change the reading experience without requiring widespread changes to the author's words.

## 22. Acceptance criteria

R3 shall be considered editorially complete when the following conditions have been satisfied.

### 22.1 Orthographic acceptance

Historical spelling has been systematically reviewed, unambiguous obsolete forms have been modernized, context-sensitive forms have received appropriate treatment, and the chosen spelling standard has been consistently applied.

### 22.2 Capitalization acceptance

Ordinary common nouns and abstract concepts follow modern capitalization conventions. Remaining unusual capitalization has an identifiable semantic, grammatical, or typographical justification.

### 22.3 Punctuation acceptance

Punctuation has been reviewed according to syntactic function. Obsolete interruptions have been reduced, grammatical boundaries are intelligible, and important rhetorical and logical relationships have been preserved.

### 22.4 Linguistic fidelity acceptance

The author's vocabulary, historical grammar, word order, and substantive propositions remain intact except for individually documented and authorized corrections.

No passage has been paraphrased, abridged, expanded, or rewritten for stylistic convenience.

### 22.5 Structural acceptance

All substantive material supplied by the working source remains represented.

Chapter organization, marginal summaries, enumerations, quotations, and specialized textual structures have been preserved in an appropriately restrained presentation.

### 22.6 Consistency acceptance

Equivalent editorial circumstances receive equivalent treatment unless a meaningful contextual distinction warrants an exception.

### 22.7 Independence acceptance

Every editorial alteration is attributable to the independently established working source, general linguistic knowledge, documented editorial conventions, or independently justified internal textual evidence.

No acceptance criterion depends upon correspondence with another modernized edition.

## 23. Final editorial decision hierarchy

When editorial principles conflict, apply the following order of precedence:

1. Preservation of substantive meaning.
2. Preservation of textual completeness.
3. Preservation of lexical identity.
4. Preservation of historical grammar and syntax.
5. Preservation of logical and argumentative structure.
6. Preservation of meaningful rhetorical distinctions.
7. Modern orthographic consistency.
8. Modern syntactic punctuation.
9. Typographical consistency.
10. Reading fluency.
11. Visual elegance.

An improvement at a lower level shall not justify damage at a higher level.

The intended result is a modern reading edition of historical prose, not a modern prose edition of historical ideas.

## 24. Coverage and limitations

This specification was informed by direct inspection of both supplied EPUB files, including their internal file structures and representative passages from the introduction and chapters I, III, VI, XIII, XVII, XXXII, and XLVI, spanning all four parts of the work.

The inspection was **sample-based rather than exhaustive**. It did not constitute a complete sentence-by-sentence collation of either edition.

Both EPUBs were accessible as structured HTML or XHTML. No PDF extraction, OCR, missing-page reconstruction, or image-based transcription was required for the inspected passages.

The standalone Gutenberg source and the original seventeenth-century printing were not independently collated during preparation of this specification. Accordingly, the specification does not attribute particular textual differences conclusively to either modernizer.

The implementation methodology and acceptance criteria are proposed procedures. They have not yet been executed against the complete R3 text.

Several editorial policy choices, including British spelling, restrained preservation of marginal summaries, the intervention classification system, and the proposed processing pipeline, are independent recommendations rather than requirements previously established by the project.

## 25. Final clean-room compliance statement

Every proposed editorial rule has been evaluated against the following requirements:

| Clean-room requirement | Result |
|---|---|
| Applicability to an unrelated seventeenth-century English work without access to the Adelaide edition | Pass |
| Communication of general linguistic knowledge or editorial methodology rather than particular expressive choices | Pass |
| Independent implementation and testing using the Gutenberg source, general linguistic knowledge, and independently constructed examples | Pass |

No Adelaide-specific replacement mappings, comparative excerpts, sentence-level revisions, textual corrections, or distinctive editorial formulations have been incorporated as implementation requirements.

The illustrative examples have been independently constructed to demonstrate general editorial principles.

The Adelaide edition was inspected during preparation of this specification. Consequently, this document should be understood as an **informed, independently implementable editorial specification**, rather than one produced under conditions of complete non-exposure to the reference edition.

For a strictly segregated clean-room implementation, the implementing editor or system should receive only this specification, the authorized working source, and permitted independent linguistic resources.

Subject to that disclosed distinction, the specification complies with the three requested clean-room rule tests.