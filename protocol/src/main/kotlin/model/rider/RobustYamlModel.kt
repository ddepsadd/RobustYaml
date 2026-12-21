package model.rider

import com.jetbrains.rd.generator.nova.Ext
import com.jetbrains.rd.generator.nova.PredefinedType
import com.jetbrains.rd.generator.nova.call
import com.jetbrains.rd.generator.nova.field
import com.jetbrains.rd.generator.nova.immutableList
import com.jetbrains.rd.generator.nova.nullable
import com.jetbrains.rider.model.nova.ide.SolutionModel

@Suppress("unused")
object RobustYamlModel : Ext(SolutionModel.Solution) {
    private val RobustDataField = structdef {
        field("name", PredefinedType.string)
        field("type", PredefinedType.string)
        field("summary", PredefinedType.string.nullable)
        field("defaultValue", PredefinedType.string.nullable)
        field("prototypeKind", PredefinedType.string.nullable)
        field("keyPrototypeKind", PredefinedType.string.nullable)
        field("dictionary", PredefinedType.bool)
        field("sequence", PredefinedType.bool)
        field("customSerializer", PredefinedType.bool)
        field("localized", PredefinedType.bool)
        field("polymorphic", PredefinedType.bool)
        field("values", immutableList(PredefinedType.string))
        field("keyValues", immutableList(PredefinedType.string))
    }

    private val RobustFieldQuery = structdef {
        field("className", PredefinedType.string)
        field("path", immutableList(PredefinedType.string))
    }

    private val RobustFieldsReply = structdef {
        field("resolved", PredefinedType.bool)
        field("fields", immutableList(RobustDataField))
    }

    private val RobustImplementationsReply = structdef {
        field("resolved", PredefinedType.bool)
        field("names", immutableList(PredefinedType.string))
    }

    init {
        call("typeFields", RobustFieldQuery, RobustFieldsReply)
        call("typeImplementations", RobustFieldQuery, RobustImplementationsReply)
        // What the code that reads the field at the end of the path does with it — roles such as
        // `spriteLayer`. The reply has the shape of the one above: resolved, and a list of names.
        call("fieldRoles", RobustFieldQuery, RobustImplementationsReply)
    }
}
