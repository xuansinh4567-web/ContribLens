package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileKind;
import com.contriblens.core.filter.IgnoreReason;

/** Một file trong một commit và cách nó được đo. */
public record FileReport(String path, String oldPath, FileKind kind, IgnoreReason ignoreReason,
                         int linesAdded, int linesDeleted) {
}
