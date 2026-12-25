package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.readlist.model.ReadList

@Serializable
data class BackupReadListItem(
    @ProtoNumber(1) var source: Long,
    @ProtoNumber(2) var mangaUrl: String,
    @ProtoNumber(3) var position: Int = 0,
)

@Serializable
data class BackupReadList(
    @ProtoNumber(1) var name: String,
    @ProtoNumber(2) var color: Int = ReadList.DEFAULT_COLOR,
    @ProtoNumber(3) var items: List<BackupReadListItem> = emptyList(),
)
