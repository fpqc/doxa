# Leviathan R4 — Supplemental Editorial Modernization Specification

## 1. Assessment of R3 and objectives for R4

R3 represents a substantial advancement in editorial philosophy over the original R2 specification. It now possesses many of the characteristics of a modern reading edition:

- Modern sentence-case capitalization.
- A substantially normalized British orthography.
- More restrained punctuation.
- Preservation of historical grammar and philosophical vocabulary.
- Subordinate, visually restrained marginal summaries.
- Improved typographical hierarchy.
- Semantic markup for selected definitions and foreign-language expressions.
- A more sophisticated EPUB presentation.

The principal remaining opportunity is **the modernization of grammatical punctuation at a deeper syntactic level**.

R3 has successfully addressed many conspicuous historical conventions, but it still frequently preserves punctuation that divides grammatical constituents, interrupts correlative constructions, or reflects historical patterns of rhetorical delivery rather than modern sentence organization.

The next revision should therefore be less concerned with conspicuous historical features and more concerned with the subtle editorial decisions that distinguish professionally copyedited prose from mechanically normalized prose.

The recommended editorial progression is:

| Edition | Principal editorial objective |
|---|---|
| R2 | Orthographic modernization with historical presentation |
| R3 | Orthographic, typographical, and general punctuation modernization |
| **R4** | **Contextually rigorous syntactic and semantic copyediting** |
| Outside the project's scope | Modernization of grammar, vocabulary, or philosophical expression |

R4 should not be substantially more modern in its language than R3. It should be more professionally edited in its presentation of that language.

This specification supplements the R3 specification. Its provisions do not supersede existing fidelity safeguards unless expressly stated.

---

## 2. Preliminary diagnostic assessment

A whole-document computational inspection of R3, supplemented by qualitative examination of representative passages, identified several areas warranting additional editorial attention.

The computational corpus comprised approximately 213,000 whitespace-delimited words from the 47 chapters, dedication, introduction, and review, including their subordinate textual apparatus.

| Diagnostic pattern | Occurrences | Editorial significance |
|---|---:|---|
| Comma immediately preceding *and*, *or*, or *nor* | 3,303 | Coordination requires further review |
| Semicolon immediately preceding selected subordinating expressions | 351 | Possible interruption of dependent clauses |
| Expressions including *that is*, *that is to say*, *in sum*, and *for example* | 612 | Explanatory punctuation warrants systematic treatment |
| Separate spelling of *every one* | 91 | Potential compound normalization |
| Separate spelling of *any one* | 28 | Potential compound normalization |
| Separate spelling of *some one* | 7 | Potential compound normalization |
| Separate spelling of *any thing* | 3 | Residual orthographic variation |
| Separate spelling of *some thing* | 2 | Residual orthographic variation |

These figures are **diagnostic counts, not counts of errors**. Many occurrences are grammatically legitimate.

They nevertheless demonstrate that R3 contains recurring classes of editorial decisions for which a more detailed specification would be useful.

The greatest potential improvement lies in resolving these recurring constructions consistently rather than increasing the general aggressiveness of modernization.

---

# Part I — Punctuation and grammatical presentation

## 3. Grammatical cohesion as the governing punctuation principle

### 3.1 Constituent integrity

R4 shall explicitly preserve the visual and grammatical unity of syntactic constituents.

The previous instruction to remove unnecessary commas should be strengthened into a positive principle:

> Words that function together as a grammatical unit should ordinarily remain together in the written presentation.

This principle applies even where the constituent is long, contains several modifiers, or would naturally be separated by a pause in oral delivery.

Historical punctuation often marks the completion of a spoken phrase. Modern punctuation should instead primarily identify the structure of the sentence.

### 3.2 Subject–predicate cohesion

Review complete grammatical subjects, including subjects containing lengthy modifiers and subordinate clauses.

Do not retain a comma before the principal verb merely because the subject is long.

| Constructed input | Expected treatment |
|---|---|
| The knowledge of those causes which govern natural things, is difficult to attain. | The knowledge of those causes which govern natural things is difficult to attain. |
| The authority which the magistrate hath received from the people, extendeth to these matters. | The authority which the magistrate hath received from the people extendeth to these matters. |
| The possession of riches without the means of preserving them, availeth little. | The possession of riches without the means of preserving them availeth little. |

The rule shall apply to complex subjects as readily as to simple subjects.

An intervening genuinely parenthetical expression may still require paired punctuation.

### 3.3 Predicate–complement cohesion

Avoid commas between predicates and their necessary complements.

Particular attention shall be given to constructions involving:

- consists in
- consisteth in
- proceeds from
- proceedeth from
- depends upon
- is understood by
- is meant by
- is called
- is nothing but
- is nothing else but
- is no other than
- is the cause of
- is sufficient to
- hath power to
- hath authority over

These expressions frequently introduce complements essential to the grammatical construction.

**Constructed input:**

> The advantage consisteth, in the certainty of the agreement.

**Expected output:**

> The advantage consisteth in the certainty of the agreement.

### 3.4 Complement clauses

Remove punctuation separating a governing expression from an essential complement clause.

**Constructed examples:**

| Input | Output |
|---|---|
| He affirmed, that the proposition was true. | He affirmed that the proposition was true. |
| It is evident, that the consequence followeth. | It is evident that the consequence followeth. |
| We may conclude, that the former opinion was erroneous. | We may conclude that the former opinion was erroneous. |
| The question is, whether the agreement be valid. | The question is whether the agreement be valid. |
| I know not, what he intended. | I know not what he intended. |

The rule applies to grammatical complements, not to every clause introduced by *that*, *whether*, or *what*.

### 3.5 Prepositional complements

Examine commas preceding prepositional phrases that complete the meaning of a verb, noun, or adjective.

**Constructed input:**

> This difference proceedeth, from the inequality of their experience.

**Expected output:**

> This difference proceedeth from the inequality of their experience.

Distinguish necessary complements from supplementary circumstances, parenthetical phrases, and detachable adverbial modifiers.

---

## 4. Coordination and parallel grammatical structures

### 4.1 Binary coordination

Give particular attention to commas between two coordinated grammatical elements.

Ordinarily, no comma shall separate two coordinated:

- Nouns.
- Adjectives.
- Verbs.
- Infinitives.
- Prepositional phrases.
- Dependent clauses.
- Objects of the same predicate.

| Constructed input | Expected output |
|---|---|
| the strength, and wisdom of men | the strength and wisdom of men |
| to examine, and determine the question | to examine and determine the question |
| by reasoning, or experience | by reasoning or experience |
| neither honour, nor riches | neither honour nor riches |
| he desireth to preserve, or increase his estate | he desireth to preserve or increase his estate |

Exceptions require a discernible grammatical, semantic, or rhetorical justification.

### 4.2 Shared-subject predicates

Where two predicates share the same grammatical subject, do not automatically retain a comma before their conjunction.

**Constructed input:**

> He examineth the evidence, and rejecteth the conclusion.

**Expected output:**

> He examineth the evidence and rejecteth the conclusion.

A comma may remain appropriate where the second predicate is unusually extended, parenthetical material intervenes, or the sentence would otherwise admit a misleading reading.

### 4.3 Independent clauses

Distinguish shared-subject predicates from genuinely independent coordinated clauses.

**Constructed example:**

> The evidence was imperfect, and the judges could not determine the matter.

The comma is appropriate because the conjunction coordinates complete clauses.

R4 shall not pursue the blanket elimination of commas before conjunctions.

### 4.4 Correlative integrity

The parts of a correlative construction shall ordinarily remain grammatically connected.

Review punctuation interrupting constructions such as:

- both ... and
- either ... or
- neither ... nor
- not only ... but also
- whether ... or
- so ... as
- so ... that
- such ... as
- as ... so
- no more ... than
- no less ... than

**Constructed examples:**

| Input | Output |
|---|---|
| either by authority; or by consent | either by authority or by consent |
| not only by custom, but also by agreement | not only by custom but also by agreement |
| so considerable, as to require examination | so considerable as to require examination |
| neither sufficient for the former purpose, nor necessary for the latter | neither sufficient for the former purpose nor necessary for the latter |
| no greater, than that which was formerly observed | no greater than that which was formerly observed |

Where a correlative construction coordinates entire independent clauses, stronger punctuation may be appropriate.

### 4.5 Parallelism

Do not punctuate repeated grammatical elements inconsistently without reason.

Where several parallel constituents have the same grammatical function, their punctuation should reflect that equivalence.

This is especially important in philosophical prose containing sequences of distinctions, definitions, causes, or consequences.

---

## 5. Comparative and consecutive constructions

### 5.1 Comparative phrases

Review historical commas immediately preceding comparative expressions introduced by *than* and *as*.

A comparative complement shall ordinarily remain attached to the expression governing it.

**Constructed input:**

> The latter opinion is no more certain, than the former.

**Expected output:**

> The latter opinion is no more certain than the former.

### 5.2 Degree and consequence

Preserve the grammatical connection between expressions of degree and their resulting clauses.

**Constructed examples:**

| Input | Output |
|---|---|
| so obscure, that few men understand it | so obscure that few men understand it |
| so great a difficulty, as cannot easily be overcome | so great a difficulty as cannot easily be overcome |
| such a difference, as altereth the conclusion | such a difference as altereth the conclusion |
| sufficiently certain, to establish the proposition | sufficiently certain to establish the proposition |

### 5.3 Superlatives and qualifying complements

Do not separate qualifying complements from superlative or limiting expressions without syntactic justification.

**Constructed input:**

> This is the greatest benefit, that can proceed from such an agreement.

**Expected output:**

> This is the greatest benefit that can proceed from such an agreement.

The grammatical and semantic distinction between restrictive and supplementary qualification must remain controlling.

### 5.4 Historical comparative idioms

Retain historically characteristic comparative constructions even where their modern equivalents would employ different words.

Punctuation modernization shall not become an indirect means of rewriting historical idiom.

---

## 6. Semicolon modernization

### 6.1 Additional scrutiny

Semicolon treatment should receive a dedicated editorial pass rather than being handled only within general punctuation modernization.

The residual patterns in R3 suggest that semicolons remain one of the more important opportunities for improvement.

### 6.2 Semicolons before dependent clauses

Review semicolons occurring before:

- because
- if
- when
- where
- though
- although
- unless
- whilst
- whereas
- as
- which
- that

A semicolon should not ordinarily divide a governing clause from a grammatically dependent clause.

**Constructed examples:**

| Input | Output |
|---|---|
| He rejected the opinion; because it was unsupported. | He rejected the opinion because it was unsupported. |
| The proposition remaineth true; although some deny it. | The proposition remaineth true although some deny it. |
| The agreement shall continue; unless either party withdraw. | The agreement shall continue unless either party withdraw. |
| He hath sufficient authority; if the appointment be lawful. | He hath sufficient authority if the appointment be lawful. |

Whether a comma is needed instead of the semicolon shall depend on the grammatical and semantic relationship.

### 6.3 Semicolons within inverted constructions

Early modern prose frequently employs extended inverted constructions in which the principal clause appears late.

R4 shall identify the entire construction before determining whether a semicolon is appropriate.

**Constructed input:**

> Though the evidence be imperfect; yet the conclusion may be true.

**Expected output:**

> Though the evidence be imperfect, yet the conclusion may be true.

Retain the historical connective *yet*. Modernize only the punctuation.

### 6.4 Semicolons in conditional constructions

Do not retain a semicolon merely because a conditional antecedent is lengthy.

**Constructed input:**

> If men were able to determine every controversy by their own judgement; there would be no necessity of a common judge.

**Expected output:**

> If men were able to determine every controversy by their own judgement, there would be no necessity of a common judge.

### 6.5 Semicolons within enumerations

Retain semicolons where they distinguish substantial parallel members containing internal punctuation.

The objective is not to achieve a uniformly low semicolon count.

An edition employing semicolons precisely may be superior to one employing fewer semicolons indiscriminately.

---

## 7. Colon modernization

### 7.1 Functional classification

Classify colons according to their function:

| Function | Ordinary treatment |
|---|---|
| Introduction of an explanation | Retain |
| Introduction of an enumeration | Retain |
| Introduction of a formal definition | Retain where grammatically appropriate |
| Separation of independent contrasting propositions | Consider semicolon or full stop |
| Introduction of a dependent clause | Reassess |
| Indication of a historical rhetorical pause | Reassess |
| Separation of a predicate from its necessary complement | Usually remove or replace |

### 7.2 Historical continuative colons

Early modern colons sometimes indicate a rhetorical division weaker than a modern full stop but stronger than a comma.

Where no explanatory or enumerative relationship exists, consider whether a semicolon better expresses the relationship.

**Constructed input:**

> The former opinion was received without examination: the latter proceeded from diligent inquiry.

**Permissible output:**

> The former opinion was received without examination; the latter proceeded from diligent inquiry.

A full stop may also be appropriate, depending on the larger argument.

### 7.3 Explanatory colons

Retain colons where they communicate a genuine relationship of explanation, amplification, or consequence.

Do not replace them merely to produce a more visually uniform text.

### 7.4 Colons before conjunctions

Review colons followed by coordinating or subordinating conjunctions.

Some are appropriate. Others represent inherited rhetorical punctuation that should be weakened or replaced.

No unconditional substitution shall be authorized.

---

## 8. Explanatory and reformulative expressions

### 8.1 Dedicated convention

R4 shall adopt consistent treatment of expressions that introduce explanations, reformulations, definitions, and examples.

Common constructions include:

- that is
- that is to say
- namely
- to wit
- in sum
- for example
- for instance
- I mean
- I say
- in other words
- as much as to say

Their punctuation shall reflect their syntactic function rather than inconsistent inherited conventions.

### 8.2 Medial reformulation

Where an expression introduces a reformulation within a sentence, ordinarily set it off with appropriate punctuation.

**Constructed example:**

> He possesseth the faculty of reasoning, that is to say, of proceeding from propositions to consequences.

### 8.3 Explanatory boundaries

Ensure that punctuation identifies where an explanation begins and ends.

**Constructed input:**

> The agreement that is to say the mutual undertaking of the parties remaineth valid.

**Expected output:**

> The agreement, that is to say, the mutual undertaking of the parties, remaineth valid.

Where several commas would obscure the hierarchy of the sentence, parentheses or dashes may be preferable.

### 8.4 Independent explanation

A colon or semicolon may be appropriate before an extended reformulation.

**Constructed example:**

> There are two principal difficulties: that is to say, the uncertainty of the evidence and the obscurity of the terms.

The choice shall depend on the completeness of the preceding construction.

### 8.5 Distinguish reformulation from ordinary grammar

The sequence *that is* does not invariably introduce an explanation.

| Construction | Treatment |
|---|---|
| the proposition that is true | No parenthetical punctuation |
| the proposition, that is, the assertion under consideration | Parenthetical punctuation |
| that is the proposition I intended | Ordinary clause |
| the consequence, that is to say, the conclusion | Reformulative punctuation |

Automation shall distinguish these functions before introducing punctuation.

---

## 9. Infinitive constructions

### 9.1 Infinitives completing predicates

Do not separate an infinitive from the expression that grammatically governs it.

**Constructed examples:**

| Input | Output |
|---|---|
| He endeavoureth, to understand the matter. | He endeavoureth to understand the matter. |
| They were unable, to determine the question. | They were unable to determine the question. |
| He hath authority, to appoint a successor. | He hath authority to appoint a successor. |

### 9.2 Infinitives expressing purpose

Distinguish essential infinitive complements from supplementary expressions of purpose.

A purpose infinitive may sometimes receive a comma, particularly where it is lengthy or where the absence of punctuation would produce ambiguity.

Do not assume that every comma preceding *to* is erroneous.

### 9.3 Parallel infinitives

Preserve the grammatical unity of coordinated infinitives.

**Constructed input:**

> to examine the causes, and to determine their effects

**Expected output:**

> to examine the causes and to determine their effects

Do not remove the repeated infinitive marker merely because contemporary style might omit it.

---

## 10. Adverbial punctuation

### 10.1 Integrated adverbs

Do not isolate ordinary adverbs from the expressions they modify solely because historical punctuation marks a rhetorical pause.

**Constructed examples:**

| Input | Output |
|---|---|
| He therefore, rejected the opinion. | He therefore rejected the opinion. |
| They may consequently, determine the matter. | They may consequently determine the matter. |
| It is, ordinarily, the consequence of ignorance. | It is ordinarily the consequence of ignorance. |
| He was, naturally, inclined to study. | He was naturally inclined to study. |

Retain paired commas where the adverb genuinely functions parenthetically.

### 10.2 Sentence-level discourse markers

Distinguish integrated adverbs from discourse markers modifying an entire proposition.

**Constructed examples:**

> Nevertheless, the argument remaineth uncertain.

> For this reason, the question requireth further consideration.

> He nevertheless retaineth his former opinion.

These constructions need not receive identical punctuation.

### 10.3 Compound introductory expressions

Avoid excessively mechanical insertion of commas after initial conjunctions and discourse markers.

Expressions such as *and therefore*, *but nevertheless*, and *for if* must be interpreted as part of the larger syntactic construction.

Do not insert a comma merely because an individual word commonly receives one in other contexts.

---

## 11. Participial and absolute constructions

### 11.1 Historical participial syntax

Preserve the author's participial constructions, including those unusual in contemporary English.

Do not replace participles with finite subordinate clauses.

### 11.2 Supplementary participial phrases

Use commas where a participial phrase provides supplementary circumstances or explanations.

**Constructed example:**

> The magistrate, having examined the evidence, pronounced his judgement.

### 11.3 Restrictive participial phrases

Do not introduce commas where a participial phrase identifies or restricts its antecedent.

**Constructed example:**

> Those persons possessing the necessary authority may determine the question.

### 11.4 Absolute constructions

Preserve historical absolute constructions and punctuate them according to their relationship to the principal clause.

**Constructed example:**

> The evidence being imperfect, the conclusion could not be certain.

The editor shall not introduce additional conjunctions or change the verbal forms.

---

## 12. Relative clauses and semantic scope

### 12.1 Enhanced review

The distinction between restrictive and nonrestrictive relative clauses should receive a more prominent place in the R4 workflow.

This is not merely a stylistic distinction. In philosophical writing, punctuation can change the class of persons, objects, or propositions to which an assertion applies.

### 12.2 Paired semantic tests

| Construction | Implication |
|---|---|
| The judges who had consented departed. | The departing judges are identified by their consent. |
| The judges, who had consented, departed. | The consent of the judges is supplementary information. |

An editor shall not transform one construction into the other without sufficient contextual evidence.

### 12.3 Historical relative pronouns

Retain relative pronouns such as *which*, *that*, *who*, *whom*, *whereof*, and *whereunto*.

Do not enforce a contemporary stylistic preference for restrictive *that* over restrictive *which*.

### 12.4 Uncertain restrictions

Where the intended scope cannot be established confidently, retain the source punctuation or flag the passage.

A grammatically smoother sentence is not preferable if it expresses a more definite philosophical interpretation than the working source supports.

---

## 13. Punctuation hierarchy

### 13.1 Internal sentence organization

R4 should establish a more coherent hierarchy of punctuation within complex sentences.

| Mark | Principal editorial function |
|---|---|
| Comma | Local grammatical separation |
| Paired commas | Supplementary or parenthetical constituents |
| Semicolon | Major parallel divisions or related independent clauses |
| Colon | Explanation, specification, or enumeration |
| Parentheses | Substantial secondary material |
| Em dash | Marked interruption or emphatic supplementation |
| Full stop | Completion of a grammatical sentence |

Historical punctuation need not be preserved where its function can be expressed more clearly through this hierarchy.

### 13.2 Nested relationships

Where a sentence contains several levels of subordination, use punctuation to communicate their relative importance.

Do not reduce all levels to commas.

Equally, do not employ semicolons merely because the sentence contains many words.

### 13.3 Whole-sentence processing

Punctuation decisions shall be made with access to the complete sentence and, ordinarily, the complete paragraph.

A punctuation mark cannot reliably be classified from a small window of adjacent words.

### 13.4 Final coherence review

After changing individual punctuation marks, reread the entire sentence.

Several individually defensible alterations may collectively produce an unclear sentence.

The final result must be evaluated as a unified grammatical construction.

---

## 14. Sentence-boundary modernization

### 14.1 Increased willingness to reconsider boundaries

The R3 specification permits exceptional sentence division. R4 should make this possibility more operationally explicit.

Historical sentences sometimes contain several propositions separated by punctuation functioning approximately like contemporary sentence boundaries.

A full stop may improve readability without altering wording or argument.

### 14.2 Conditions for division

Sentence division may be authorized where:

1. Both resulting sentences are grammatically complete.
2. The division does not interrupt a correlative construction.
3. No governing clause is separated from a dependent clause.
4. No word addition, deletion, or reordering is required.
5. The relationship between the propositions remains clear.
6. The division does not alter the scope of a qualification.
7. The resulting rhythm remains consistent with historical formal prose.

### 14.3 Constructed example

**Input:**

> The former opinion proceedeth from experience; the latter is established by reasoning: but neither can be received without examination.

**Permissible treatment:**

> The former opinion proceedeth from experience; the latter is established by reasoning. But neither can be received without examination.

The treatment changes the presentation of the propositions, not their wording.

### 14.4 No numerical target

Do not set a maximum sentence length or a target number of sentence divisions.

Long sentences are not inherently defective.

Sentence division shall remain a qualitative editorial decision.

### 14.5 Preserve conjunctions at sentence openings

Do not delete *and*, *but*, *for*, or other historical connective expressions when introducing a new sentence boundary.

Contemporary editorial preferences against sentence-initial conjunctions shall not override textual fidelity.

---

# Part II — Orthography and house style

## 15. Residual historical spelling

### 15.1 Second-generation spelling audit

R3 has already eliminated many conspicuous historical spellings.

R4 should therefore concentrate on less obvious forms that may resemble legitimate historical vocabulary while possessing established modern orthographic equivalents.

The audit shall distinguish:

| Category | Treatment |
|---|---|
| Obsolete spelling of an existing word | Modernize |
| Historical inflection of an existing word | Preserve |
| Historical lexical variant with distinct identity | Ordinarily preserve |
| Historical word with obsolete meaning | Preserve |
| Probable transcription error | Investigate separately |
| Modern British spelling variant | Resolve through house style |

This distinction should be applied systematically rather than relying on whether an expression sounds archaic.

### 15.2 Variant stems

Review historical spelling variants occurring throughout related word families.

A successful modernization of one form should prompt examination of its derivatives and inflections.

**Independently constructed illustration:**

| Historical family | Modern orthographic family |
|---|---|
| perswade, perswaded, perswasion | persuade, persuaded, persuasion |
| compleat, compleatly, compleatness | complete, completely, completeness |
| subtil, subtilty | subtle, subtlety, where lexical identity is established |

The editor shall verify that members of an apparent word family actually represent orthographic variants rather than distinct historical words.

### 15.3 Obsolete intermediate forms

Do not assume that a word is fully modernized merely because it no longer resembles seventeenth-century spelling.

Some forms may remain intermediate between the original historical form and accepted contemporary orthography.

Where the lexical identity is independently established, normalize to the selected modern standard.

### 15.4 Dictionary-based verification

Construct an independent orthographic reference list from historical dictionaries, contemporary dictionaries, and general linguistic knowledge.

Do not derive it from another edition.

Entries should record:

- Historical form.
- Proposed modern spelling.
- Relevant lexical identity.
- Permitted inflections.
- Contextual restrictions.
- Evidence.
- Known exceptions.

---

## 16. Indefinite pronouns and compound expressions

### 16.1 More comprehensive treatment

R3 retains a number of separately written expressions that may correspond to contemporary closed compounds.

R4 should explicitly distinguish grammatical compounds from combinations of independent words.

| Historical form | Possible modern treatment |
|---|---|
| every one | everyone |
| any one | anyone |
| some one | someone |
| any body | anybody |
| some body | somebody |
| any thing | anything |
| some thing | something |
| every thing | everything |
| no thing | nothing |

These mappings are context-sensitive and must not be applied universally.

### 16.2 Grammatical distinction

**Constructed examples:**

| Input | Expected output |
|---|---|
| Every one desireth knowledge. | Everyone desireth knowledge. |
| Every one of these propositions requireth proof. | Every one of these propositions requireth proof. |
| If any one hath information, let him speak. | If anyone hath information, let him speak. |
| If any one of these arguments be false, the conclusion failleth. | If any one of these arguments be false, the conclusion failleth. |
| He found some thing worthy of consideration. | He found something worthy of consideration. |
| No thing possessing these properties can be otherwise constituted. | Retain separate words if they carry a deliberate classificatory meaning. |

### 16.3 Philosophically significant word division

Early modern philosophical writing may distinguish between an ordinary indefinite pronoun and a noun denoting an entity.

Where the author's argument depends on *thing*, *one*, or *body* retaining its independent lexical significance, preserve the separation.

---

## 17. Prefixes and compound nouns

### 17.1 Consistent prefix treatment

Adopt explicit conventions for commonly occurring prefixes and combining forms.

| Form | Recommended convention |
|---|---|
| self- | Generally hyphenated in productive compounds |
| non- | Follow contemporary lexical convention |
| pre- | Generally closed unless ambiguity or established usage requires a hyphen |
| re- | Generally closed unless distinction or readability requires a hyphen |
| anti- | Follow contemporary lexical convention |
| co- | Follow selected British house style |
| over- | Generally closed in established compounds |
| under- | Generally closed in established compounds |

### 17.2 Productive historical compounds

Where a historical compound lacks a firmly established contemporary spelling, use a transparent and internally consistent convention.

Do not replace an unfamiliar historical compound with a modern synonym.

### 17.3 Distinguish lexical compounds from ordinary phrases

For example, a compound denoting an established disposition may require hyphenation where a free combination of the same words would not.

The decision must follow lexical and grammatical analysis.

---

## 18. Modern British spelling conventions

### 18.1 Explicit house style

R3 declares British English as its language standard. R4 should define that standard more precisely.

British English permits multiple legitimate spellings in several categories.

Consistency therefore requires editorial choices beyond merely selecting `en-GB`.

### 18.2 Recommended house-style decisions

| Category | Recommended convention |
|---|---|
| -our / -or | Prefer British *-our* |
| -re / -er | Prefer British *-re* in applicable words |
| -ise / -ize | Prefer *-ise* where both are legitimate |
| -isation / -ization | Prefer *-isation* |
| Defence / defense | Prefer *defence* |
| Licence / license | Distinguish noun *licence* from verb *license* |
| Practice / practise | Distinguish noun *practice* from verb *practise* |
| Judgement / judgment | Prefer *judgement* as general house style |
| Acknowledgement / acknowledgment | Prefer *acknowledgement* |
| Enquiry / inquiry | Select a consistent dictionary-supported convention |
| Focused / focussed | Select one recognized variant |

These are house-style recommendations, not assertions that the alternatives are incorrect British English.

### 18.3 Historical forms outside the convention

Do not allow modern British spelling rules to override historical inflections, protected quotations, proper names, or deliberate linguistic examples.

### 18.4 Variant consistency report

Produce a report listing potentially competing forms throughout the work.

Contextually legitimate distinctions shall be excluded from automatic replacement.

---

## 19. Historical contractions and elisions

### 19.1 Preserve grammatical identity

Distinguish obsolete orthography from meaningful contraction and elision.

Where a contraction represents an identifiable historical grammatical construction, preserve it unless the modernization merely normalizes its written punctuation.

### 19.2 Do not expand systematically

Do not expand all contractions into their component words.

Likewise, do not introduce contractions merely to make the prose sound more contemporary.

### 19.3 Apostrophe normalization

Normalize the apostrophe's typographical form and grammatical placement.

Do not modernize an entire historical construction under the justification of correcting an apostrophe.

---

## 20. Numbers and ordinal expressions

### 20.1 Preserve representational form

Retain written-out numbers as words and numerical figures as figures unless their presentation clearly results from an inconsistent transcription convention.

Do not impose modern journalistic number rules on historical philosophical prose.

### 20.2 Ordinal forms

Normalize inconsistent punctuation surrounding ordinal numerals where necessary.

Preserve the underlying ordinal value.

### 20.3 Chapter references

Use a consistent convention for references to parts, chapters, sections, and verses.

Distinguish formal designations from generic references.

Do not change Roman numerals to Arabic numerals, or vice versa, solely to make the work appear more modern.

---

# Part III — Capitalization, emphasis, and definitions

## 21. Semantic capitalization refinement

### 21.1 Move beyond common-noun lowercasing

R3 has substantially normalized capitalization. The remaining work should focus on semantic distinctions rather than another blanket lowercasing pass.

Particular attention shall be given to words capable of functioning both as ordinary nouns and proper designations.

### 21.2 Religious terminology

Establish a documented policy for religious expressions.

| Usage | Recommended treatment |
|---|---|
| Proper designation of a deity | Capitalize |
| Generic reference to a deity | Lowercase |
| Proper designation of a religious text | Capitalize |
| Generic references to sacred writings | Lowercase where appropriate |
| Names of recognized religious traditions | Capitalize |
| Generic ecclesiastical offices | Lowercase |
| Divine pronouns | Do not introduce reverential capitalization |
| Formal religious titles | Apply semantic capitalization |

Do not determine capitalization solely from a word's theological importance.

### 21.3 Contextual religious distinctions

Certain terms can denote a particular named entity in one passage and a general concept in another.

The house style must permit such distinctions.

Consistency means treating equivalent usages equivalently, not forcing every occurrence of a word to have the same capitalization.

### 21.4 Geographical expressions

Distinguish recognized geographical designations from ordinary directions.

**Constructed examples:**

| Construction | Treatment |
|---|---|
| he travelled west | Lowercase |
| the political institutions of the West | Capitalize where functioning as a recognized designation |
| the eastern provinces | Lowercase |
| a named historical geographical region | Capitalize |

### 21.5 Philosophical personification

Retain capitalization only where the passage independently establishes a proper name, personification, or allegorical designation.

Do not restore capitalization simply because lowercasing makes a technical term less visually prominent.

---

## 22. Treatment of definitions

### 22.1 Recognize definitional structure

Definitions are among the most important structural components of philosophical prose.

R4 should distinguish:

- Formal definitions.
- Informal explanations.
- Etymological discussions.
- Equivalences between expressions.
- Illustrative examples.
- Mere occurrences of technical vocabulary.

### 22.2 Restrained semantic markup

R3 already employs selected semantic definition markup.

R4 may extend this practice where a term is unmistakably being defined.

Semantic markup shall not change the wording or imply that every explanation constitutes a formal definition.

### 22.3 Visual restraint

A defined term need not be prominently bolded or italicized.

Where typographical distinction is introduced for a legitimate editorial purpose, it shall follow one consistent and restrained convention.

### 22.4 Words mentioned as words

Distinguish linguistic mention from ordinary use.

**Constructed examples:**

> By justice is understood a certain disposition of the will.

> The word *justice* is derived from another expression.

The latter contains a word discussed as a linguistic object and may warrant italics under general editorial convention.

The former need not automatically receive typographical emphasis.

### 22.5 Do not reconstruct lost emphasis speculatively

The transcriber's notes included in R3 explicitly identify a limitation in the working transcription: some historical italic emphasis was represented through initial capitalization.

Consequently, capitalization normalization may remove distinctions that cannot subsequently be recovered from the working transcription alone.

R4 shall not attempt to reconstruct such distinctions through intuition.

The publication should acknowledge this limitation explicitly.

---

## 23. Quotations and quotation punctuation

### 23.1 Consistent quotation convention

Adopt a documented quotation style.

A conventional British publishing style using single quotation marks for primary quotations and double quotation marks for quotations within quotations is recommended.

Alternatively, the existing double-quotation convention may be retained if applied consistently.

The choice is independent of the modernization's fidelity objectives.

### 23.2 Logical punctuation

Place punctuation according to whether it belongs to the quoted material or to the surrounding sentence.

This is especially appropriate for philosophical prose discussing individual words, propositions, and definitions.

### 23.3 Quoted fragments

Do not treat a quoted word or fragment as a complete grammatical sentence.

Avoid automatic capitalization and punctuation insertion within quoted fragments.

### 23.4 Formal quotations

Distinguish formal quotations from linguistic mention and editorial emphasis.

Do not create quotation boundaries solely because a proposition resembles a definition.

### 23.5 Preservation of uncertainty

The working transcription introduced quotation marks as a means of representing certain original italic passages.

Where the original quotation boundaries cannot be determined independently from the working source, preserve existing boundaries unless the grammatical evidence strongly warrants correction.

---

# Part IV — Textual integrity and source defects

## 24. Dedicated textual anomaly review

### 24.1 Separate anomaly detection from modernization

R4 should establish a more systematic review of probable transcription defects.

Qualitative inspection of R3 reveals passages containing grammatical or lexical anomalies that merit investigation independently of modernization.

Their resolution must not be attempted by reference to another modernized edition.

### 24.2 Detect anomalous function words

Review passages containing apparently misplaced:

- Prepositions.
- Conjunctions.
- Articles.
- Pronouns.
- Auxiliary verbs.
- Negations.
- Relative markers.

These words often receive less attention than unusual nouns and adjectives, but their corruption can materially affect meaning.

### 24.3 Distinguish historical grammar from corruption

An apparent anomaly is not necessarily an error.

Before authorizing a correction, consider whether it reflects:

- Historically permissible syntax.
- Ellipsis.
- Inversion.
- An obsolete idiom.
- An unfamiliar word sense.
- A deliberate rhetorical construction.
- A probable transcription defect.

### 24.4 Confidence threshold

A proposed correction shall be incorporated only where the intended reading is strongly recoverable from authorized evidence.

A more fluent alternative is not sufficient justification.

### 24.5 Minimal correction

Where correction is authorized, make the smallest alteration necessary.

Do not rewrite surrounding prose.

### 24.6 Internal concordance

Use occurrences elsewhere in the authorized working source to investigate unusual constructions.

Repeated usage may establish that an apparent anomaly belongs to the author's language.

Conversely, a unique malformed occurrence may warrant scrutiny, although uniqueness alone is not evidence of corruption.

---

## 25. Character encoding and Unicode

### 25.1 Explicit UTF-8 processing

All EPUB text shall be decoded explicitly as UTF-8 or according to its verified declared encoding.

Do not rely upon automatic character-encoding detection where the correct encoding is already established.

During examination of R3, automatic decoding of certain XHTML contents produced apparent corruption of typographical apostrophes. Direct UTF-8 decoding showed that at least the inspected raw source was correctly encoded.

This illustrates a potential defect in the editorial processing pipeline rather than an established defect in R3 itself.

### 25.2 Unicode normalization

Apply an appropriate Unicode normalization policy, preferably NFC for ordinary text.

Avoid transformations that erase meaningful character distinctions.

### 25.3 Mojibake detection

Check the final EPUB for:

- Replacement characters.
- Misdecoded apostrophes.
- Misdecoded quotation marks.
- Unexpected control characters.
- Invalid character sequences.
- Accidental invisible characters.
- Corrupted accented letters.

A diagnostic shall distinguish actual file corruption from artifacts introduced by extraction software.

### 25.4 Inline markup boundaries

Ensure that transitions between ordinary text, italic text, foreign-language spans, and definition markup do not introduce erroneous spaces or remove necessary spaces.

**Constructed illustration:**

```html
The word <i>ratio</i>, in this sense, signifieth reasoning.
```

Text extraction and publication rendering should both preserve the punctuation immediately following the inline element.

### 25.5 Canonical extraction

Maintain a canonical text-extraction procedure that respects inline element boundaries.

Do not insert a space between every HTML text node.

Such extraction can create false punctuation anomalies and undermine editorial audits.

---

## 26. Foreign-language treatment

### 26.1 Consistent language identification

Identify foreign-language passages through semantic language markup where their language is established.

### 26.2 Protect transliterated expressions

The working transcription represents some non-Latin characters using ordinary Latin letters.

Do not reconstruct an original foreign alphabet solely because a transliteration resembles a familiar expression.

Such reconstruction may introduce readings not established by the working source.

### 26.3 Foreign spelling

Do not apply English orthographic modernization rules to protected foreign-language material.

Foreign spelling corrections require separate linguistic justification.

### 26.4 Foreign expressions incorporated into English

Distinguish ordinary English loanwords from unassimilated foreign expressions.

Use contemporary dictionary practice as an independent authority for typographical treatment.

---

# Part V — Marginal summaries and EPUB presentation

## 27. Treatment of inherited marginal summaries

### 27.1 Assessment of R3 presentation

R3 retains the inherited marginal summaries and presents them as visually subordinate headings, supported by structural markup and navigation.

This is a valuable design decision because it preserves information while reducing the prominence of historical apparatus.

R4 should refine this treatment rather than discard the summaries.

### 27.2 Separate editorial status from visual appearance

Marginal summaries should be distinguishable from:

- Chapter titles.
- Modern editorial annotations.
- Formal subdivisions authored as headings.
- Ordinary running prose.

Their visual treatment should reflect their function as historical marginal apparatus.

### 27.3 Punctuation in dependent summaries

Some marginal summaries are grammatically dependent upon preceding summaries or form a sequence of abbreviated propositions.

Do not automatically treat every summary as an independent sentence.

Normalize their punctuation according to their structural relationship.

### 27.4 Fragment headings

Do not introduce terminal full stops into ordinary fragment headings.

Retain question marks or other terminal punctuation where grammatically meaningful.

### 27.5 Initial capitalization

Use sentence case consistently.

Preserve proper nouns and independently meaningful capitalization.

Do not convert headings into contemporary descriptive paraphrases.

### 27.6 Alternative presentation

Consider offering two independently generated EPUB presentations from the same canonical textual source:

| Presentation | Characteristics |
|---|---|
| Reading edition | Marginal summaries minimally intrusive |
| Study edition | Marginal summaries visibly prominent and fully navigable |

Both shall preserve the same underlying text.

Generating separate presentation variants may be more reliable than depending on interactive features inconsistently supported by EPUB readers.

---

## 28. Navigation accessibility

### 28.1 Existing R3 implementation

R3 contains subordinate navigation lists marked with the HTML `hidden` attribute.

This provides a compact visible contents page, but the accessibility and discoverability of those subordinate entries may vary between reading systems.

### 28.2 Navigation policy

R4 shall distinguish between:

- Visible contents presentation.
- Machine-readable EPUB navigation.
- Internal structural anchors.
- Optional study-oriented navigation.

A compact contents page should not inadvertently make subordinate navigation inaccessible.

### 28.3 Cross-platform testing

Test the final EPUB in multiple representative reading systems.

Verify that chapter and subordinate anchors remain functional and that hidden elements behave as intended.

Do not assume that a valid XHTML document guarantees identical navigation behavior across EPUB applications.

### 28.4 Stable identifiers

Preserve stable identifiers for passages and marginal summaries between editions wherever practical.

This permits citation, annotation, regression testing, and comparison of independently produced revisions.

---

## 29. Specialized layouts

### 29.1 Tables and classifications

Preserve the hierarchical relationships expressed by specialized textual arrangements.

The representation of classifications and taxonomies shall not merely reproduce their contents as an undifferentiated sequence of words.

### 29.2 Reflowability

Specialized structures shall remain intelligible on narrow screens.

Do not rely exclusively on fixed widths, horizontal position, or desktop-sized displays.

### 29.3 Reading order

Ensure that the underlying document reading order reflects the logical relationships within the structure.

Visual appearance alone is insufficient.

### 29.4 Extraction fidelity

Verify that a plain-text extraction of a specialized structure does not unintentionally duplicate, omit, or reorder its components.

Such structures may require separate extraction and fidelity checks.

---

## 30. Typography and publication polish

### 30.1 Preserve reading-system controls

Avoid styling that prevents readers from adjusting font size, typeface, line spacing, or colour preferences.

The publication should remain a flexible reading edition.

### 30.2 Consolidate stylesheet conventions

R3's stylesheet contains later declarations that override earlier declarations for certain elements.

This is not inherently incorrect, but R4 should consolidate the final intended styling into a coherent stylesheet where practical.

Benefits include:

- Easier maintenance.
- More predictable rendering.
- Clearer visual hierarchy.
- Reduced accidental conflicts.
- Simpler publication validation.

### 30.3 Subordinate headings

Retain a visual distinction between subordinate summaries and principal text, but avoid spacing that repeatedly interrupts the reader's progression.

### 30.4 Paragraph presentation

Maintain a consistent distinction between ordinary paragraph openings, paragraphs following headings, quotations, and specialized textual components.

Paragraph indentation should be controlled by semantic position rather than manual whitespace.

### 30.5 Decorative typography

Decorative elements should not alter the textual contents.

Small capitals, ornamental spacing, and other display treatments shall be implemented through styling where practical.

### 30.6 Ampersands

Adopt a specific policy governing ampersands.

Recommended treatment:

- Preserve ampersands in historically significant title-page presentation where appropriate.
- Normalize ordinary abbreviational ampersands in running prose where they merely represent the word *and*.
- Preserve formal symbols and protected material.
- Apply a consistent convention to marginal summaries.

This policy shall be based on the function of the symbol rather than indiscriminate replacement.

---

# Part VI — Improved editorial methodology

## 31. Move from replacement-based editing to construction-based editing

The most consequential methodological recommendation for R4 is to process grammatical constructions rather than isolated punctuation patterns.

### 31.1 Replacement-based approach

A replacement-based approach identifies a surface pattern and changes it.

For example:

```text
", that" → " that"
```

This is insufficient because the same sequence may serve several grammatical functions.

### 31.2 Construction-based approach

A construction-based approach identifies the relationship between the surrounding constituents.

For example:

```text
Identify whether "that" introduces:

1. An essential complement clause.
2. A restrictive relative clause.
3. A demonstrative expression.
4. A supplementary reformulation.
5. Another grammatical construction.

Determine punctuation only after classification.
```

### 31.3 Editorial consequence

The latter approach is slower and more context-sensitive, but it is substantially more likely to produce professionally edited historical prose.

R4 should be designed around this methodology.

---

## 32. Dedicated syntactic editorial passes

The R3 processing pipeline should be supplemented by the following specialized passes.

| Pass | Scope | Principal objective |
|---|---|---|
| R4-A | Subject–predicate relationships | Remove unnecessary syntactic interruption |
| R4-B | Predicate–complement relationships | Restore constituent cohesion |
| R4-C | Coordination | Normalize binary and complex coordination |
| R4-D | Correlative constructions | Preserve grammatical unity |
| R4-E | Comparatives and degree constructions | Remove obsolete internal punctuation |
| R4-F | Semicolons | Resolve inappropriate clause separation |
| R4-G | Colons | Clarify explanatory relationships |
| R4-H | Reformulative expressions | Normalize explanatory punctuation |
| R4-I | Relative and participial clauses | Preserve semantic scope |
| R4-J | Adverbial expressions | Remove unnecessary isolation |
| R4-K | Sentence boundaries | Permit independently justified divisions |
| R4-L | Residual orthography | Resolve remaining spelling inconsistencies |
| R4-M | Textual anomalies | Investigate probable transcription defects |
| R4-N | Holistic reading review | Evaluate the complete revised passage |
| R4-O | Publication validation | Verify the EPUB implementation |

These passes may be combined operationally, provided that their individual editorial purposes remain distinguishable.

---

## 33. Punctuation candidate classification

Automated diagnostics should classify suspicious punctuation into categories before editorial review.

Recommended classification codes:

| Code | Meaning |
|---|---|
| P-SUBJ | Possible subject–predicate interruption |
| P-COMP | Possible predicate–complement interruption |
| P-COORD | Possible unnecessary coordination punctuation |
| P-CORREL | Possible interrupted correlative construction |
| P-COMPARE | Possible interrupted comparative construction |
| P-INF | Possible interrupted infinitive construction |
| P-SEMIDEP | Possible semicolon before dependent material |
| P-COLON | Colon requiring functional classification |
| P-REFORM | Reformulative expression requiring review |
| P-ADV | Possibly unnecessary adverbial punctuation |
| P-REL | Relative clause requiring scope review |
| P-PART | Participial construction requiring review |
| P-BOUND | Possible inappropriate sentence boundary |
| P-AMBIG | Semantically consequential punctuation uncertainty |

Candidate generation shall not authorize changes automatically.

---

## 34. Editorial intensity classes

Not all passages require the same level of intervention.

R4 should distinguish three classes of punctuation modernization.

| Class | Description | Treatment |
|---|---|---|
| Routine | Grammatical function is unambiguous | Modernize consistently |
| Interpretive | Several punctuation treatments are possible without substantial semantic difference | Select the clearest consistent treatment |
| Sensitive | Punctuation may affect philosophical meaning or logical scope | Require heightened review |

Sensitive passages include definitions, conditions, exceptions, quantifications, negations, legal propositions, theological arguments, and classifications.

Where confidence is inadequate, preserve the source reading.

---

## 35. Anti-drift verification

### 35.1 Compare against Gutenberg

R4 shall not be verified solely against R3.

Since R3 is already a modified edition, exclusive comparison against R3 cannot detect errors introduced during earlier revisions.

The canonical fidelity comparison shall remain the authorized Gutenberg source.

### 35.2 Compare against R3

A secondary comparison against R3 shall identify the changes introduced specifically during the R4 revision.

Both comparisons are necessary for different purposes.

| Comparison | Purpose |
|---|---|
| Gutenberg → R4 | Overall fidelity |
| R3 → R4 | Revision accountability |
| Gutenberg → R3 | Identification of inherited alterations |

### 35.3 Protect function words

Changes to function words should receive particularly stringent review.

An apparently trivial substitution involving a preposition, conjunction, modal, or pronoun may alter an argument more substantially than a conspicuous spelling modernization.

### 35.4 Reversibility

Where practical, store each nonmechanical alteration in a form that permits reconstruction of the preceding reading.

R4 should be auditable rather than merely reproducible.

---

## 36. Language-model editorial instruction

If an AI system is employed, supplement the existing modernization instruction with the following independent editorial mandate:

> Edit the passage as a contemporary copy editor specializing in historical English prose. Preserve every lexical item, historical grammatical form, and the order of the author's propositions unless a separately authorized correction applies. Analyze complete grammatical constructions rather than individual punctuation patterns. Remove punctuation that unnecessarily divides subjects from predicates, predicates from complements, coordinated constituents, correlative constructions, or comparative expressions. Reevaluate semicolons and colons according to their grammatical functions. Clarify subordinate and parenthetical relationships without altering their semantic scope. Preserve historical idiom, vocabulary, repetition, and rhetorical character. Do not rewrite the author's language to make it more elegant or contemporary. When the intended grammatical relationship is uncertain, retain the existing reading and flag the passage.

The implementing system shall not receive another modernized edition as an editorial target.

---

# Part VII — Expanded independent regression suite

## 37. Positive modernization tests

All examples below are independently constructed.

| Test input | Expected output |
|---|---|
| The knowledge of causes, is necessary. | The knowledge of causes is necessary. |
| He affirmeth, that the conclusion is true. | He affirmeth that the conclusion is true. |
| The question is, whether the proposition be admitted. | The question is whether the proposition be admitted. |
| It proceedeth, from ignorance of the matter. | It proceedeth from ignorance of the matter. |
| He examineth, and compareth the evidence. | He examineth and compareth the evidence. |
| Neither by force; nor by persuasion. | Neither by force nor by persuasion. |
| So great a difficulty, as cannot be overcome. | So great a difficulty as cannot be overcome. |
| No greater benefit, than that which was promised. | No greater benefit than that which was promised. |
| He rejected the opinion; because it was uncertain. | He rejected the opinion because it was uncertain. |
| Though the matter be difficult; yet it may be understood. | Though the matter be difficult, yet it may be understood. |
| He endeavoureth, to attain knowledge. | He endeavoureth to attain knowledge. |
| He therefore, considered the matter again. | He therefore considered the matter again. |
| Every one desireth some benefit. | Everyone desireth some benefit. |
| He acted from self conceit. | He acted from self-conceit. |

---

## 38. Negative modernization tests

The following changes shall be rejected.

| Authorized input | Unauthorized output | Reason |
|---|---|---|
| He hath knowledge. | He has knowledge. | Historical grammar |
| Whereof the consequence followeth. | From which the consequence follows. | Grammatical rewriting |
| He desireth felicity. | He desires happiness. | Lexical substitution |
| Neither the one nor the other. | Neither. | Abridgment |
| Though it be difficult, yet it is possible. | Although it is difficult, it is possible. | Historical syntax and connective deletion |
| He hath power and authority. | He hath authority. | Removal of potentially distinct concepts |
| He reasoneth from the effect to the cause. | He infers the cause from the effect. | Paraphrase |
| He shall determine the matter. | He will determine the matter. | Potentially consequential modal substitution |

---

## 39. Ambiguity and preservation tests

| Input | Required treatment |
|---|---|
| Every one of the propositions is true. | Preserve separate spelling |
| Everyone hath some knowledge. | Preserve closed compound |
| The men who consented departed. | Preserve restrictive structure |
| The men, who had all consented, departed. | Preserve supplementary structure |
| He examined the evidence, and his companion recorded it. | Preserve appropriate independent-clause comma |
| He examined and recorded the evidence. | Preserve integrated coordination |
| He acted, not from ignorance, but from design. | Evaluate contrastive punctuation; do not remove mechanically |
| The proposition is this: no conclusion can proceed without premises. | Preserve explanatory colon |
| He was unable to determine the matter; the evidence was imperfect. | Preserve appropriate independent-clause semicolon |
| The word *body* is here employed in a particular sense. | Preserve linguistic mention |

The test suite must reward justified nonintervention as well as successful modernization.

---

## 40. Holistic paragraph test

An additional class of tests shall evaluate complete constructed paragraphs rather than isolated sentences.

**Constructed input:**

> The Knowledge of the Causes of things, is not obtained by the bare remembrance of their Effects; because the same Effect may proceed from divers Causes. And therefore, he that would determine the Matter, must examine, not only the Effect it self; but also the circumstances, that accompanied it.

**Expected treatment:**

> The knowledge of the causes of things is not obtained by the bare remembrance of their effects because the same effect may proceed from divers causes. And therefore he that would determine the matter must examine not only the effect itself but also the circumstances that accompanied it.

This test demonstrates coordinated application of spelling, capitalization, punctuation, compounding, and grammatical cohesion rules.

It also verifies that modernization can produce substantial improvements in fluency without substituting vocabulary or historical grammatical forms.

---

# Part VIII — Acceptance standards and priorities

## 41. R4 qualitative priorities

| Priority | Area | Expected improvement |
|---|---|---|
| Critical | Subject–predicate cohesion | More natural grammatical flow |
| Critical | Predicate–complement cohesion | Reduced historical syntactic interruption |
| Critical | Binary coordination | Less distracting internal punctuation |
| Critical | Semicolon treatment | Clearer dependent and independent relationships |
| Critical | Correlative constructions | More intelligible extended sentences |
| Critical | Lexical fidelity | Prevention of cumulative editorial drift |
| High | Comparative constructions | Smoother expression of degree and contrast |
| High | Reformulative expressions | Clearer definitions and explanations |
| High | Residual spelling | Greater appearance of professional consistency |
| High | Compound normalization | Reduction of inconspicuous orthographic archaisms |
| High | Relative-clause treatment | Preservation of philosophical scope |
| Moderate | Colon treatment | Improved explanatory hierarchy |
| Moderate | Sentence boundaries | Greater readability of selected long passages |
| Moderate | Religious capitalization | Greater semantic consistency |
| Moderate | Quotation conventions | More coherent publication style |
| Moderate | Textual anomaly review | Independently justified accuracy improvements |
| Moderate | EPUB navigation | Improved accessibility |
| Low | Decorative typography | Further visual refinement |
| Prohibited | Grammatical rewriting | Preserve historical language |
| Prohibited | Vocabulary simplification | Preserve lexical and philosophical identity |

The next revision should devote substantially more attention to the first twelve categories than to decorative presentation.

---

## 42. Quantitative diagnostics

R4 should produce diagnostic reports for:

- Commas before conjunctions.
- Commas before complement clauses.
- Commas before comparative complements.
- Commas before infinitives.
- Semicolons before dependent clauses.
- Colons before conjunctions.
- Reformulative expressions.
- Residual historical spellings.
- Competing orthographic variants.
- Separately written indefinite pronouns.
- Unbalanced punctuation.
- Unauthorized lexical changes.
- Suspected transcription anomalies.
- Invalid structural markup.

### 42.1 No numerical modernization quota

These reports shall not establish mandatory reductions.

A lower punctuation count is not inherently superior.

A higher modernization rate is not inherently evidence of greater editorial quality.

### 42.2 Review status

Each diagnostic category should report:

| Status | Meaning |
|---|---|
| Modernized | Change authorized and applied |
| Retained | Existing treatment independently justified |
| Deferred | Insufficient evidence for a confident alteration |
| Protected | Excluded by a fidelity or structural rule |
| False positive | Diagnostic pattern does not represent an editorial issue |

This distinguishes systematic review from indiscriminate normalization.

---

## 43. Independent qualitative reading assessment

Select substantial continuous passages from throughout the work, covering different forms of discourse:

- Philosophical exposition.
- Definitions.
- Deductive reasoning.
- Political argument.
- Legal discussion.
- Historical narrative.
- Theological exposition.
- Scriptural interpretation.
- Rhetorical criticism.

Evaluate the passages as continuous reading material before examining individual changes.

### 43.1 Assessment rubric

| Criterion | Weight |
|---|---:|
| Preservation of meaning | 25% |
| Lexical and grammatical fidelity | 20% |
| Syntactic punctuation quality | 20% |
| Orthographic consistency | 10% |
| Reading fluency | 10% |
| Rhetorical fidelity | 5% |
| Typographical consistency | 5% |
| Structural presentation | 5% |

These weights are proposed independent editorial priorities, not measurements derived from another edition.

### 43.2 Fidelity gate

Regardless of the weighted score, a passage shall fail if it contains:

- An unauthorized lexical substitution.
- A missing proposition.
- A consequential change in logical scope.
- An invented textual correction.
- A materially altered grammatical relationship.
- An undocumented substantive omission.

Readability cannot compensate for loss of fidelity.

---

## 44. Desired endpoint

The intended result of R4 is a text in which the historical character resides primarily in the author's language rather than in the editor's preservation of obsolete written conventions.

The reader should continue to encounter:

- *hath*, *doth*, and other historical grammatical forms.
- Historical vocabulary and idiom.
- Long and carefully qualified arguments.
- Characteristic rhetorical constructions.
- Philosophical terminology.
- Historical theological and political discourse.

The reader should encounter substantially fewer:

- Unnecessary commas separating grammatical constituents.
- Semicolons interrupting dependent constructions.
- Inconsistent compound spellings.
- Obsolete rhetorical punctuation.
- Ambiguous typographical hierarchies.
- Distracting orthographic inconsistencies.

**The distinguishing quality of R4 should be grammatical transparency without linguistic modernization.**

---

# Part IX — Coverage, report card, and clean-room compliance

## 45. Coverage and limitations

This specification was prepared through direct examination of `Leviathan-r3.epub`.

The EPUB was successfully opened as a ZIP-based publication, and its XHTML documents, package metadata, stylesheet, navigation document, and transcriber's notes were inspected.

### 45.1 Coverage achieved

| Material | Coverage |
|---|---|
| EPUB internal file inventory | Complete |
| Presence of all 47 numbered chapters | Complete |
| Computational extraction of chapter prose | Whole-document |
| Selected punctuation-pattern counts | Whole-document |
| Selected orthographic-pattern counts | Whole-document |
| XHTML structural inspection | Computational survey with qualitative samples |
| Metadata | Direct inspection |
| Stylesheet | Direct inspection |
| Navigation implementation | Direct inspection |
| Transcriber's notes | Direct inspection |
| Qualitative grammatical analysis | Representative samples |
| Sentence-by-sentence editorial review | Not exhaustive |
| Gutenberg-to-R3 fidelity collation | Not performed |
| Comparison against another modernized edition during this revision | Not performed |
| Actual EPUB rendering across reading systems | Not performed |

The computational inspection covered the supplied R3 textual material broadly. The qualitative grammatical assessment was sample-based.

No claim is made that every sentence, punctuation mark, spelling, or structural element was individually reviewed.

### 45.2 Extraction limitations

No PDF extraction, OCR, or missing-page reconstruction was required.

An automatic character-decoding artifact was encountered during extraction. Direct inspection of the corresponding UTF-8 XHTML demonstrated that the inspected apostrophe corruption was an extraction artifact rather than necessarily a defect in the EPUB.

Some computational counts include subordinate textual apparatus and specialized structures. Consequently, they should be interpreted as approximate editorial diagnostics rather than definitive bibliographical measurements.

### 45.3 Source fidelity limitations

The standalone Gutenberg source was not independently collated against R3 during this assessment.

Accordingly, the report cannot establish whether particular anomalies originated in Gutenberg, R2, R3, or an earlier transcription.

The proposed correction procedures are specifications for subsequent implementation, not claims that particular corrections have already been independently verified.

---

## 46. R3 editorial quality report card

The following grades are provisional qualitative assessments, supported by representative reading and computational inspection rather than exhaustive collation.

| Editorial dimension | R3 grade | Assessment |
|---|---|---|
| General modernization philosophy | A | Well-defined conservative reading-edition approach |
| Capitalization | A− | Substantially normalized |
| General spelling modernization | B+ | Strong, with residual orthographic opportunities |
| Compound spelling | B− | Further context-sensitive normalization desirable |
| British house-style consistency | B+ | Established but could be more precisely specified |
| Historical grammatical preservation | A− | Strong in inspected passages |
| Philosophical vocabulary preservation | A− | Strong in inspected passages |
| Subject–predicate punctuation | B− | Recurring historical interruptions |
| Predicate–complement punctuation | C+ | Important remaining opportunity |
| Coordination punctuation | B− | Considerable scope for refinement |
| Correlative punctuation | B− | Requires more construction-sensitive editing |
| Semicolon modernization | C+ | Significant remaining opportunity |
| Colon modernization | B− | Further functional review desirable |
| Reformulative punctuation | B− | Greater systematic consistency needed |
| Parenthetical presentation | B+ | Generally improved, with remaining complexities |
| Sentence-boundary treatment | B | Conservative and generally defensible |
| Marginal summary preservation | A | Valuable structural preservation |
| Marginal summary presentation | A− | Restrained and thoughtfully implemented |
| Semantic markup | B+ | Useful foundation |
| EPUB typography | A− | Coherent presentation, subject to rendering verification |
| EPUB navigation | B+ | Strong structure, with possible accessibility refinements |
| Demonstrated source fidelity | Not graded | Independent collation required |
| Demonstrated textual completeness | Not graded | Presence of chapters verified, but not full source correspondence |

### Overall provisional assessment: B+

R3 is already a credible modern reading edition of historical philosophical prose.

Its principal limitation is not excessive archaism in spelling or typography. It is the persistence of historical punctuation within grammatical constructions that otherwise appear modernized.

A successful R4 would therefore represent a substantial qualitative improvement even if the number of lexical alterations were negligible.

---

## 47. Clean-room rule audit

Every proposed supplemental rule was evaluated against the three requested clean-room tests.

| Rule category | Applicable to unrelated seventeenth-century prose? | General linguistic or editorial methodology? | Independently implementable and testable? |
|---|---|---|---|
| Constituent cohesion | Pass | Pass | Pass |
| Coordination | Pass | Pass | Pass |
| Correlative constructions | Pass | Pass | Pass |
| Comparatives | Pass | Pass | Pass |
| Semicolons | Pass | Pass | Pass |
| Colons | Pass | Pass | Pass |
| Reformulative expressions | Pass | Pass | Pass |
| Infinitives | Pass | Pass | Pass |
| Adverbial punctuation | Pass | Pass | Pass |
| Participial constructions | Pass | Pass | Pass |
| Relative-clause scope | Pass | Pass | Pass |
| Punctuation hierarchy | Pass | Pass | Pass |
| Sentence division | Pass | Pass | Pass |
| Residual orthography | Pass | Pass | Pass |
| Indefinite pronouns | Pass | Pass | Pass |
| Compound spelling | Pass | Pass | Pass |
| British house style | Pass | Pass | Pass |
| Contractions and elisions | Pass | Pass | Pass |
| Capitalization | Pass | Pass | Pass |
| Definitional markup | Pass | Pass | Pass |
| Quotation conventions | Pass | Pass | Pass |
| Textual anomaly investigation | Pass | Pass | Pass |
| Character encoding | Pass | Pass | Pass |
| Foreign-language protection | Pass | Pass | Pass |
| Marginal apparatus | Pass | Pass | Pass |
| EPUB navigation | Pass | Pass | Pass |
| Typography | Pass | Pass | Pass |
| Editorial processing methodology | Pass | Pass | Pass |
| Fidelity verification | Pass | Pass | Pass |
| Independent regression testing | Pass | Pass | Pass |
| Qualitative acceptance criteria | Pass | Pass | Pass |

Publication-specific recommendations concerning R3's stylesheet, structural markup, and navigation are based directly on the supplied R3 file. They are not derived from another edition.

---

## 48. Final clean-room compliance statement

| Compliance requirement | Status |
|---|---|
| Direct examination of the authorized revision | Pass |
| Honest disclosure of inspection coverage | Pass |
| Distinction between diagnostics and established errors | Pass |
| No new consultation of the Adelaide edition | Pass |
| No Adelaide-derived replacement mappings | Pass |
| No Adelaide sentence-level comparison targets | Pass |
| No imported Adelaide textual corrections | Pass |
| Independently constructed examples | Pass |
| Generalizable editorial rules | Pass |
| Independent implementation methodology | Pass |
| Independent acceptance criteria | Pass |
| Disclosure of editorial policy choices | Pass |
| Exhaustive verification of R3 fidelity | Not performed |
| Complete non-exposure to Adelaide across the conversation | Not satisfied |

This supplemental specification was developed from examination of R3 and the independent application of general grammatical, linguistic, editorial, and publication principles.

The Adelaide edition was not reopened or consulted during this assessment. However, the preceding conversation contains a comparison involving that edition. Complete historical non-exposure cannot therefore be claimed.

All proposed implementation rules have been formulated to remain independently applicable to unrelated historical texts, without access to Adelaide or any other modernized edition.

For a strictly segregated clean-room implementation, the implementing editor or system should receive only the authorized Gutenberg source, R3, the general editorial specifications, and permitted independent linguistic resources.

**Final determination: The R4 specification passes the requested three-part clean-room rule audit, subject to the disclosed distinction between independently implementable editorial methodology and complete prior non-exposure.**