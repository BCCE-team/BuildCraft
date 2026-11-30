"""Common assertion used by the independent source parity validators."""


def require_condition(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)
