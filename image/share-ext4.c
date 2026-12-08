#define _GNU_SOURCE
#include <dlfcn.h>
#include <stdlib.h>
#include <ext2fs/ext2fs.h>
#include <ext2fs/hashmap.h>

/* mke2fs -d uses the same libext2fs writer as e2fsdroid but has no -s flag. */
errcode_t ext2fs_initialize(const char *name, int flags,
                            struct ext2_super_block *param, io_manager manager,
                            ext2_filsys *fs)
{
    __typeof__(&ext2fs_initialize) initialize = dlsym(RTLD_NEXT, "ext2fs_initialize");
    if (!initialize)
        return EXT2_ET_UNIMPLEMENTED;
    errcode_t error = initialize(name, flags, param, manager, fs);
    if (error)
        return error;
    (*fs)->block_sha_map = ext2fs_hashmap_create(ext2fs_djb2_hash, free, 4096);
    if (!(*fs)->block_sha_map)
        return EXT2_ET_NO_MEMORY;
    (*fs)->flags |= EXT2_FLAG_SHARE_DUP;
    ext2fs_set_feature_shared_blocks((*fs)->super);
    ext2fs_mark_super_dirty(*fs);
    return 0;
}
