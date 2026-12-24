# Modules expose concrete services

A module's public face is its concrete `Service` classes and its domain types in the module's base package. Everything else is package-private or in a sub-package, and Spring Modulith fails the build on a reach inside. Entities are the persistence model: they carry `jakarta.persistence` annotations and there is no second model beside them. An interface exists only where there is more than one implementation, which in practice means a system outside niskora: `ObjectStorage` and the AI provider.

We chose this over a strict hexagonal layout because the layout would pay for two shortcuts we already take on purpose. Incoming ports add nothing, since Modulith already guards the boundary. A separate persistence model adds nothing, since niskora's entities are plain rows and [ADR 0002](0002-use-case-tests-run-against-real-postgresql.md) rules out faking repositories, which is the main reason to hide them behind a port.

## Considered options

- **Strict hexagonal layout** (an incoming use case interface per operation, outgoing repository ports, a separate persistence model with mappers): rejected. Every operation would need an interface that has one implementation, and every entity would need a second class and a mapper that only copies fields. The boundary it protects is already enforced by Modulith, and repositories are never faked, so the ports would have no second implementation.
- **Concrete services and entities as the persistence model:** chosen. Fewer classes, and a reader follows a call from the controller to the row without crossing a port.
- **Each module chooses:** rejected because one rule is easier to follow, for people and for coding agents, than a choice made module by module.

## Consequences

- The rules of a module belong in its domain classes, tested with plain JUnit. A rule that leaks into a `Service` is fixed by moving it into the domain, as #103 does for `identity`.
- Another module calls a `Service` directly, so the signature of a public `Service` is a contract between modules and changes with care.
- An interface is added when a second implementation appears, not before.
- jMolecules is a later option, once aggregates with references between them arrive.
