package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ShownWrite

/** The confirmation that a sheet for this very write makes once [text] is typed in it: the friction of every write today. */
internal fun typed(
    cluster: ClusterId,
    target: WriteTarget,
    action: MachineAction,
    text: String = target.hostname,
    acknowledgedUnknown: String? = null,
): Confirmation.Typed = Confirmation.Typed(text, ShownWrite(cluster, target, action.kind), acknowledgedUnknown)
