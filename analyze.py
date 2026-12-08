#!/usr/bin/env python3
"""Convenience launcher: python3 analyze.py <file.apk|file.so|file.sh>"""
import sys
from android_analyzer.cli import main

if __name__ == "__main__":
    sys.exit(main())
