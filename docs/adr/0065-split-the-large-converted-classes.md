---
status: accepted
date: 2026-12-25
decision-makers: João Pedro Magalhães
---

# 0065 Split the large converted classes by the state they own

## Context and Problem Statement

Sprint 18d settles the 17 places marked `(Sprint 18d backlog)`: classes that the conversion to Kotlin kept whole (see the [roadmap](../roadmap.md#sprint-18d-splitting-the-large-converted-classes)). detekt, run at `4890cf68b` without the size suppressions, finds five classes over 600 lines (`ControllerHandler`, `Game`, `MediaCodecDecoderRenderer`, `MediaCodecHelper` and `NvConnection`) and more with over 11 functions, private ones included. Several tasks split them at the same time, on code that runs for each input event and each video frame, on several threads. What becomes a class of its own, where does it live, who owns the shared state, and what may stay whole?

## Decision Drivers

* No regression that is hard to trace (owner, 2026-12-25). Behaviour, order and threads stay the same.
* The code must be easier to maintain and to grow (owner, 2026-12-25). A split that only moves a large class to another file does not help.
* Tests, the JNI, the manifest and start intents bind some names.
* Input and video code must not allocate for each event or each frame.

## Considered Options

* Keep the classes whole, each with a written reason.
* Split by size, until each file is under the limit.
* Split by owned state, and leave whole what one lock or one fixed interface holds together.

## Decision Outcome

Chosen option: "Split by owned state, and leave whole what one lock or one fixed interface holds together", because it gives each class one job and does not change who may write what, or when.

1. **A new class owns something.** It owns a piece of state with the functions that change it, or it is a set of pure functions with no state. A closed group of functions with no state of its own that is not pure, such as finding which address of a PC answers, may be a class too, when one place calls it and it does not call back. A function that only reads a current value (decision 4) is not a call back. A group of functions that only reads and writes the fields of its old class is not split until those fields have one owner.
2. **A new class passes detekt with no size suppression:** no `LargeClass`, `TooManyFunctions` or `LongParameterList`. A group that is too large for one class becomes two owners, or stays.
3. **It lives beside its source.** It is Kotlin, `internal`, in the same module and package. No name that the JNI, the manifest or an intent binds changes.
4. **Shared state has one owner.** Another class gets the owner, or a function that reads the value when it is used. It never gets a copy taken when it was built, unless the value never changes. A field of the packet of a pad (its buttons, sticks and triggers) had several writers before, by input path: the context of the pad is its owner, and the writers stay the same ones.
5. **A lock stays the same object, with one owner.** The owner holds the lock and the state that it guards. A class beside it may use that lock, and never makes a second one for the same state. The order in which locks are taken does not change.
6. **The old class stays the entry point.** It keeps its name and its public functions, and hands the work over. Callers do not change, except where a card says so.
7. **Moving and changing are different commits.** Tests that reach into a private field are adapted first, in a commit of their own. A test that calls a moved function directly cannot compile against both places, so the commit that moves it changes the receiver of that call, and nothing else of the test. A `refactor:` commit then moves the code with no change to it but what the new place needs: its receiver, its visibility, its imports, and the owner through which it reaches a field. Tidying comes after, in another commit.
8. **Pinned before moved.** Before a group moves, one-line mutants of its old code show what the tests do not see. A mutant that lives and is a real gap gets a test first.
9. **No new allocation** for each input event, packet, sensor report or video frame.
10. **What stays says why,** in the form of [ADR 0062](0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md), decision 7: `// Kept (BORE-N): <reason>`. A reason names what holds the class together: a fixed interface, a lock, state that every function shares, or the public functions of an entry point that hand the work over (decision 6). Functions are not merged or inlined only to come under the limit.
11. **The three cores go last, each alone:** the pad packets under `inputLock`, the input and recovery cycle of the decoder, and the start, stop and failures of the stream screen. A core moves only when every mutant of its old code is caught or explained, its threading tests pass 5,000 times under load, two reviews approve it, and the S22 shows the same results as before. If not, it stays, under decision 10.

### Consequences

* Good, because each class has one job and one owner of its state, so a later change has a smaller place to look at.
* Good, because a regression points at one small move, and each pull request can be tested against the build before it.
* Bad, because the old classes keep many short functions that only hand the work over, and keep `TooManyFunctions` with a reason.
* Bad, because the sprint has many commits and pull requests for no change that a user sees.

## Pros and Cons of the Options

### Keep the classes whole, each with a written reason

* Good, because nothing can break.
* Bad, because every later change to pads, video or the stream screen still means reading thousands of lines.

### Split by size, until each file is under the limit

* Good, because the size rules pass without exceptions.
* Bad, because the parts share the same fields through each other, so the code is spread out but not simpler, and locks get more than one owner.

### Split by owned state, and leave whole what one lock or one fixed interface holds together (chosen)

* Good, because the borders follow what the code already keeps together.
* Bad, because some classes stay over the limits, with a reason.
